//go:build !linux && !darwin && !windows

package report

func systemVersion() string { return "" }
