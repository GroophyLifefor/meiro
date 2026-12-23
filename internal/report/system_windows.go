package report

import (
	"strconv"

	"golang.org/x/sys/windows"
)

// systemVersion is the version of Windows with its build, such as
// "11 (26100)". Windows 11 still calls itself 10; its builds start at 22000.
func systemVersion() string {
	info := windows.RtlGetVersion()
	major := info.MajorVersion
	if major == 10 && info.BuildNumber >= 22000 {
		major = 11
	}
	return strconv.Itoa(int(major)) + " (" + strconv.Itoa(int(info.BuildNumber)) + ")"
}
