package httpapi

import (
	"context"
	"encoding/json/jsontext"
	"net/http"
	"strings"

	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/catalog"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/contract"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/module"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/provider"
	"github.com/Fanju6/NetProxy-Magisk/src/native/netproxy/internal/service"
)

func (s *Server) readNodes(ctx context.Context, r *http.Request) (contract.Result, error) {
	group, err := resourceGroupQuery(r)
	if err != nil {
		return contract.Result{}, err
	}
	data, err := service.ReadNodes(ctx, s.controlOptions(), group)
	return contract.Success("node.list", "节点列表", data), err
}

func (s *Server) readNode(ctx context.Context, r *http.Request) (contract.Result, error) {
	group, tag, err := resourceNodeQuery(r)
	if err != nil {
		return contract.Result{}, err
	}
	document, err := catalog.GroupNode(ctx, s.options.CatalogRoot, group, tag)
	if err != nil {
		return contract.Result{}, err
	}
	content, err := provider.Marshal(ctx, document)
	return contract.Success("node.loaded", "节点配置已读取", jsontext.Value(content)), err
}

func (s *Server) exportNode(ctx context.Context, r *http.Request) (contract.Result, error) {
	group, tag, err := resourceNodeQuery(r)
	if err != nil {
		return contract.Result{}, err
	}
	data, err := catalog.ExportGroupNode(ctx, s.options.CatalogRoot, group, tag)
	return contract.Success("node.exported", "节点分享链接已生成", data), err
}

type resourceNodeContent struct {
	GroupID       string `json:"group_id"`
	Content       string `json:"content"`
	AllowInsecure bool   `json:"allow_insecure"`
}

func (s *Server) addNode(ctx context.Context, r *http.Request) (contract.Result, error) {
	var input resourceNodeContent
	if err := resourceDecode(r, &input); err != nil {
		return contract.Result{}, err
	}
	if input.GroupID == "" {
		input.GroupID = "default"
	}
	if err := resourceGroupID(input.GroupID, false); err != nil {
		return contract.Result{}, err
	}
	if strings.TrimSpace(input.Content) == "" {
		return contract.Result{}, invalid("节点内容不能为空")
	}
	data, err := module.NodeAppendContent(ctx, s.options, input.GroupID, []byte(input.Content), input.AllowInsecure)
	return contract.Success("node.added", "节点已加入本地配置", data), err
}

func (s *Server) editNode(ctx context.Context, r *http.Request) (contract.Result, error) {
	group, tag, err := resourceNodeQuery(r)
	if err != nil {
		return contract.Result{}, err
	}
	var input struct {
		Content       string `json:"content"`
		AllowInsecure bool   `json:"allow_insecure"`
	}
	if err := decodeRequest(r, &input); err != nil {
		return contract.Result{}, err
	}
	if strings.TrimSpace(input.Content) == "" {
		return contract.Result{}, invalid("节点内容不能为空")
	}
	data, err := module.NodeEditContent(ctx, s.options, group, tag, []byte(input.Content), input.AllowInsecure)
	return contract.Success("node.edited", "节点已更新", data), err
}

func (s *Server) removeNode(ctx context.Context, r *http.Request) (contract.Result, error) {
	if err := resourceEmptyBody(r); err != nil {
		return contract.Result{}, err
	}
	group, tag, err := resourceNodeQuery(r)
	if err != nil {
		return contract.Result{}, err
	}
	data, err := module.NodeRemove(ctx, s.options, group, tag)
	return contract.Success("node.removed", "节点已删除", data), err
}

func (s *Server) importNodes(ctx context.Context, r *http.Request) (contract.Result, error) {
	var input struct {
		Content       string `json:"content"`
		AllowInsecure bool   `json:"allow_insecure"`
	}
	if _, err := resourceQuery(r); err != nil {
		return contract.Result{}, err
	}
	if err := decodeRequest(r, &input); err != nil {
		return contract.Result{}, err
	}
	if strings.TrimSpace(input.Content) == "" {
		return contract.Result{}, invalid("导入内容不能为空")
	}
	data, err := module.NodeImportContent(ctx, s.options, []byte(input.Content), input.AllowInsecure)
	return contract.Success("node.imported", "文件节点已加入本地配置", data), err
}
