package pgoworkload

import (
	"context"
	"os"
	"testing"
	"time"

	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/catalog"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/paths"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/service"
	"github.com/NetProxy-Project/NetProxy/src/netproxyd/internal/serviceapi"
)

const homeEnvironment = "NETPROXY_PGO_HOME"

func BenchmarkAndroidPGO(b *testing.B) {
	home := os.Getenv(homeEnvironment)
	if home == "" {
		b.Skipf("仅用于 Android PGO 采样；请设置 %s", homeEnvironment)
	}
	layout := paths.New(home)
	layout.InstallRoot = "/data/adb/modules/netproxy"
	if _, err := os.Stat(layout.HostConfig()); err != nil {
		b.Fatalf("模块配置不可用: %v", err)
	}
	options := service.Options{
		CatalogRoot:    layout.Catalog(),
		HostConfig:     layout.HostConfig(),
		SingBoxConfig:  paths.SingBoxConfig(layout.SingBoxDir()),
		StateFile:      layout.ServiceState(),
		ProgressDir:    layout.ProgressDir(),
		WorkerPIDFile:  layout.WorkerPID(),
		SingBoxPath:    layout.SingBox(),
		ServiceAPI:     &serviceapi.Runtime{Config: paths.RuntimeConfig(layout.Runtime())},
		RequestTimeout: 2 * time.Second,
	}

	b.Run("ServiceStatus", func(b *testing.B) {
		b.ReportAllocs()
		for range b.N {
			if _, err := service.ReadStatus(context.Background(), options); err != nil {
				b.Fatal(err)
			}
		}
	})

	b.Run("NodeSnapshot", func(b *testing.B) {
		b.ReportAllocs()
		for range b.N {
			if _, err := service.ReadNodes(context.Background(), options, ""); err != nil {
				b.Fatal(err)
			}
		}
	})

	b.Run("RuntimeBuild", func(b *testing.B) {
		b.ReportAllocs()
		for range b.N {
			if _, err := catalog.BuildRuntime(context.Background(), layout.Catalog()); err != nil {
				b.Fatal(err)
			}
		}
	})
}
