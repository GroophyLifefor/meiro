package report

import (
	"os"
	"strings"
)

// systemVersion is the kernel's version, such as "7.0".
func systemVersion() string {
	release, err := os.ReadFile("/proc/sys/kernel/osrelease")
	if err != nil {
		return ""
	}
	// "7.0.0-48-generic": the patch and the build say little.
	parts := strings.SplitN(strings.TrimSpace(string(release)), ".", 3)
	return strings.Join(parts[:min(2, len(parts))], ".")
}
