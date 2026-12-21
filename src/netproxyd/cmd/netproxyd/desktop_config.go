package main

import (
	"crypto/rand"
	"encoding/json/jsontext"
	json "encoding/json/v2"
	"errors"
)

func desktopConfig(content []byte) ([]byte, error) {
	return desktopMainConfig(content, rand.Text())
}

func desktopMainConfig(content []byte, secret string) ([]byte, error) {
	var root map[string]jsontext.Value
	if err := json.Unmarshal(content, &root); err != nil {
		return nil, err
	}
	var experimental map[string]any
	if err := json.Unmarshal(root["experimental"], &experimental); err != nil {
		return nil, err
	}
	clash, ok := experimental["clash_api"].(map[string]any)
	if !ok {
		return nil, errors.New("缺少默认 Clash API 配置")
	}
	clash["secret"] = secret
	var services []map[string]any
	if err := json.Unmarshal(root["services"], &services); err != nil {
		return nil, err
	}
	for _, service := range services {
		if service["type"] == "api" {
			service["secret"] = secret
		}
	}
	var err error
	root["experimental"], err = json.Marshal(experimental, json.Deterministic(true))
	if err != nil {
		return nil, err
	}
	root["services"], err = json.Marshal(services, json.Deterministic(true))
	if err != nil {
		return nil, err
	}
	return json.Marshal(root, json.Deterministic(true), jsontext.WithIndent("  "))
}
