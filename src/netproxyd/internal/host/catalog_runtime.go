package host

import (
	"context"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"slices"
	"strings"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/catalog"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/inbound"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/provider"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/service"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/subscription"
)

func nativeResourceTags(config map[string]jsontext.Value) ([]string, error) {
	tags := []string{"Compatible"}
	for _, key := range []string{"providers", "outbounds", "endpoints"} {
		raw, exists := config[key]
		if !exists {
			continue
		}
		var entries []struct {
			Tag string `json:"tag"`
		}
		if err := json.Unmarshal(raw, &entries); err != nil {
			return nil, fmt.Errorf("invalid %s: %w", key, err)
		}
		for _, entry := range entries {
			tags = append(tags, entry.Tag)
		}
	}
	return tags, nil
}

func validateProviderNamespace(tag string, nativeTags []string) error {
	if !catalog.ValidProviderName(tag) {
		return &service.Error{Code: "catalog.provider_conflict", Message: "资源名称无效，请修改资源名称: " + tag}
	}
	for _, native := range nativeTags {
		if native == tag || strings.HasPrefix(native, tag+"/") {
			return &service.Error{Code: "catalog.provider_conflict", Message: "资源 Provider 与原生配置标签冲突: " + native}
		}
	}
	return nil
}

func readCatalogConfig(options Options) (map[string]jsontext.Value, error) {
	content, err := os.ReadFile(paths.SingBoxConfig(options.SingBoxDir))
	if err != nil {
		return nil, err
	}
	return configObject(content)
}

type policyReferences struct {
	Tag       string   `json:"tag"`
	Type      string   `json:"type"`
	UseAll    bool     `json:"use_all_providers"`
	Providers []string `json:"providers"`
	Outbounds []string `json:"outbounds"`
	Default   string   `json:"default"`
}

func readPolicyReferences(config map[string]jsontext.Value) ([]policyReferences, error) {
	var outbounds []policyReferences
	if raw, ok := config["outbounds"]; ok {
		if err := json.Unmarshal(raw, &outbounds); err != nil {
			return nil, err
		}
	}
	return outbounds, nil
}

func (g policyReferences) isGroup() bool {
	return service.IsPolicyGroupType(g.Type)
}

func (g policyReferences) needsAnyProvider() bool {
	return g.isGroup() && g.UseAll && len(g.Outbounds) == 0
}

func hasNativeProviders(config map[string]jsontext.Value) bool {
	var entries []jsontext.Value
	return json.Unmarshal(config["providers"], &entries) == nil && len(entries) != 0
}

func validateConfiguredCatalogProviders(config map[string]jsontext.Value, providers []jsontext.Value) error {
	groups, err := readPolicyReferences(config)
	if err != nil {
		return err
	}
	if len(providers) == 0 && !hasNativeProviders(config) && slices.ContainsFunc(groups, policyReferences.needsAnyProvider) {
		return &service.Error{Code: "catalog.provider_missing", Message: "策略组需要至少一个出站或可用 Provider"}
	}
	available := make(map[string]bool, len(providers))
	nativeTags, err := nativeResourceTags(config)
	if err != nil {
		return err
	}
	for _, raw := range providers {
		var item struct {
			Tag string `json:"tag"`
		}
		if err := json.Unmarshal(raw, &item); err != nil {
			return err
		}
		if err := validateProviderNamespace(item.Tag, nativeTags); err != nil {
			return err
		}
		available[item.Tag] = true
	}
	var nativeProviders []struct {
		Tag string `json:"tag"`
	}
	if raw, ok := config["providers"]; ok {
		if err := json.Unmarshal(raw, &nativeProviders); err != nil {
			return err
		}
		for _, item := range nativeProviders {
			available[item.Tag] = true
		}
	}
	for _, group := range groups {
		if !group.isGroup() || group.UseAll {
			continue
		}
		for _, tag := range group.Providers {
			if !available[tag] {
				return &service.Error{Code: "catalog.provider_missing", Message: "引用的 Provider 不存在或没有节点: " + tag}
			}
		}
	}
	return nil
}

func runtimeHasProvider(ctx context.Context, options Options, groupID string) bool {
	content, err := os.ReadFile(paths.RuntimeConfig(options.RuntimeDir))
	if err != nil {
		return false
	}
	var config struct {
		Providers []struct {
			Tag string `json:"tag"`
		} `json:"providers"`
	}
	if json.Unmarshal(content, &config) != nil {
		return false
	}
	tag, err := catalog.RuntimeTag(ctx, options.CatalogRoot, groupID)
	if err != nil {
		return false
	}
	for _, item := range config.Providers {
		if item.Tag == tag {
			return true
		}
	}
	return false
}

// ProviderCommitGuard serializes the short subscription commit with configuration
// writes. The Catalog locks are already held here, so never wait for lifecycle.
func ProviderCommitGuard(options Options, autoName bool) func(string, provider.Document, *catalog.Metadata) (func(), error) {
	return func(id string, document provider.Document, candidate *catalog.Metadata) (func(), error) {
		lock, err := acquireLifecycleLock(options.StateFile)
		if err != nil {
			return nil, &subscription.Error{Code: "subscription.busy", Message: "服务配置正在变更，请稍后更新订阅"}
		}
		if _, err := os.Stat(configTransactionPath(options)); !os.IsNotExist(err) {
			lock.release()
			return nil, &subscription.Error{Code: "subscription.busy", Message: "有未完成的配置事务，请先恢复服务配置"}
		}
		if err := validateCandidate(options, id, document, candidate, autoName); err != nil {
			lock.release()
			if value, ok := errors.AsType[*service.Error](err); ok {
				return nil, &subscription.Error{Code: value.Code, Message: value.Message}
			}
			if problem, ok := errors.AsType[*inbound.ValidationError](err); ok && len(problem.Diagnostics) > 0 {
				return nil, &subscription.Error{Code: problem.Diagnostics[0].Code, Message: problem.Error()}
			}
			return nil, &subscription.Error{Code: "provider.invalid", Message: "无法验证订阅节点与原生配置的引用关系"}
		}
		return lock.release, nil
	}
}

// Candidate validation is called while the Catalog mutation lock is held.
func validateResourceCandidate(options Options, id string, document provider.Document) error {
	metadata, err := catalog.LoadMetadataLocked(filepath.Join(options.CatalogRoot, id, "meta.json"), id)
	if err != nil {
		return err
	}
	return validateCandidate(options, id, document, &metadata, false)
}

func validateCandidate(options Options, id string, document provider.Document, metadata *catalog.Metadata, autoName bool) error {
	config, err := readCatalogConfig(options)
	if err != nil {
		return err
	}
	tags, err := nativeResourceTags(config)
	if err != nil {
		return err
	}
	members := make(map[string]bool)
	for _, node := range provider.Inspect(document) {
		members[node.Tag] = true
	}
	if len(members) > 0 {
		if conflict := validateTUNProvider(document); conflict != nil {
			network, err := inbound.LoadFor(options.InboundConfig, options.Platform)
			if err != nil {
				return err
			}
			if network.RedirectEnabled() {
				return conflict
			}
		}
		// Only the initial download may replace the provisional hostname.
		// Allocate under the same locks as the Provider commit.
		proposed := metadata.Name
		if autoName && metadata.Revision == 1 {
			for _, value := range []string{metadata.ProfileTitle, metadata.FileName} {
				if value = strings.TrimSpace(value); catalog.ValidProviderName(value) {
					proposed = value
					break
				}
			}
		}
		name, err := catalog.AllocateNameLocked(options.CatalogRoot, id, proposed, tags)
		if err != nil {
			return err
		}
		if autoName && metadata.Revision == 1 {
			metadata.Name = name
		}
		if err := validateProviderNamespace(metadata.Name, tags); err != nil {
			return err
		}
		if name != metadata.Name {
			return &service.Error{Code: "catalog.provider_conflict", Message: "资源 Provider 名称重复，请修改资源名称: " + metadata.Name}
		}
	}
	outbounds, err := readPolicyReferences(config)
	if err != nil {
		return err
	}
	if len(members) == 0 && !hasNativeProviders(config) && slices.ContainsFunc(outbounds, policyReferences.needsAnyProvider) {
		other, err := catalog.HasOtherProviderLocked(options.CatalogRoot, id)
		if err != nil {
			return err
		}
		if !other {
			return providerInUse(metadata.Name)
		}
	}
	return validateProviderReferences(config, outbounds, metadata.Name, members)
}

func providerInUse(tag string) error {
	return &service.Error{Code: "catalog.provider_in_use", Message: "原生配置仍引用 " + tag + " 或其中的节点，请先修改引用"}
}

func validateProviderReferences(config map[string]jsontext.Value, outbounds []policyReferences, tag string, members map[string]bool) error {
	blocked := providerInUse(tag)
	missing := func(value string) bool {
		member, ok := strings.CutPrefix(value, tag+"/")
		return ok && !members[member]
	}
	for _, group := range outbounds {
		// A still-referenced Provider can change its members; core warns and
		// falls back when the configured default vanishes from that Provider.
		canFallback := len(members) > 0 && (group.UseAll || slices.Contains(group.Providers, tag))
		if group.isGroup() && (!group.UseAll && len(members) == 0 && slices.Contains(group.Providers, tag) ||
			slices.ContainsFunc(group.Outbounds, missing) ||
			group.Type == "selector" && missing(group.Default) && !canFallback) {
			return blocked
		}
	}
	// Native routes, DNS and dialers may refer to a qualified member directly.
	var check func(any) bool
	check = func(value any) bool {
		switch value := value.(type) {
		case map[string]any:
			for key, child := range value {
				if target, ok := child.(string); ok {
					if (key == "detour" || key == "outbound" || key == "final") && missing(target) {
						return true
					}
				} else if check(child) {
					return true
				}
			}
		case []any:
			return slices.ContainsFunc(value, check)
		}
		return false
	}
	for _, key := range []string{"route", "dns", "outbounds", "endpoints", "providers", "http_clients", "services"} {
		if raw, ok := config[key]; ok {
			var section any
			if err := json.Unmarshal(raw, &section); err != nil {
				return err
			}
			if check(section) {
				return blocked
			}
		}
	}
	return nil
}

type resourceChange struct {
	options     Options
	id          string
	transaction *configApplyTransaction
}

func (c *resourceChange) validate(document provider.Document, structureChanged bool) error {
	if err := validateResourceCandidate(c.options, c.id, document); err != nil {
		return err
	}
	if !structureChanged {
		return nil
	}
	return c.begin()
}

func (c *resourceChange) begin() error {
	if !configProcessRunning(c.options.SingBoxPath) {
		return nil
	}
	transaction, err := beginConfigApply(c.options, "")
	if err != nil {
		return err
	}
	for _, name := range []string{"meta.json", "provider.json"} {
		path := filepath.Join(c.options.CatalogRoot, c.id, name)
		snapshot, err := createConfigSnapshot(transaction.directory, "catalog-"+name, path)
		if err != nil {
			return errors.Join(err, transaction.cleanup())
		}
		transaction.journal.Catalog = append(transaction.journal.Catalog, snapshot)
	}
	if err := transaction.writeJournal(); err != nil {
		return errors.Join(err, transaction.cleanup())
	}
	c.transaction = transaction
	return nil
}

func (c *resourceChange) finish(ctx context.Context, component string, result catalog.MutationResult, mutationErr error) (catalog.MutationResult, error) {
	if c.transaction == nil {
		return result, mutationErr
	}
	err := mutationErr
	if err == nil {
		err = applyCatalogReload(ctx, c.options, c.transaction)
	} else {
		err = rollbackConfigApply(c.options, c.transaction, err)
	}
	if err == nil {
		return result, nil
	}
	if c.transaction.journal.Phase == "rolled_back" {
		return catalog.MutationResult{}, &service.Error{Code: component + ".runtime_sync_failed",
			Message: "资源变更失败，已恢复原有配置和节点", Data: map[string]any{"persisted": false, "rolled_back": true}}
	}
	return result, &service.Error{Code: component + ".runtime_sync_failed",
		Message: "未能确认资源变更或恢复结果", Data: map[string]any{"runtime_synced": false, "cause": err.Error()}}
}

func applyCatalogReload(ctx context.Context, options Options, transaction *configApplyTransaction) error {
	err := transaction.setPhase("reload_started")
	if err == nil {
		err = configReload(ctx, options)
	}
	if err == nil {
		err = transaction.commit()
	}
	if err != nil {
		return rollbackConfigApply(options, transaction, err)
	}
	return nil
}
