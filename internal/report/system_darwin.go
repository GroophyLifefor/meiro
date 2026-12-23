package report

import "golang.org/x/sys/unix"

// systemVersion is the version of macOS, such as "26.1".
func systemVersion() string {
	version, err := unix.Sysctl("kern.osproductversion")
	if err != nil {
		return ""
	}
	return version
}
