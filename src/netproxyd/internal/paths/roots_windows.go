package paths

import (
	"os"
	"path/filepath"
)

const exeSuffix = ".exe"

func homeDir() string             { return filepath.Join(os.Getenv("ProgramData"), "NetProxy") }
func stateDir(home string) string { return filepath.Join(home, "runtime", "state") }
