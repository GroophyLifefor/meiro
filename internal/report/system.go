package report

import (
	"runtime"
	"strings"
)

// System names the operating system and its version, such as "Linux 7.0".
func System() string {
	name := map[string]string{"linux": "Linux", "darwin": "macOS", "windows": "Windows"}[runtime.GOOS]
	if name == "" {
		name = runtime.GOOS
	}
	return strings.TrimSpace(name + " " + systemVersion())
}
