//go:build !linux && !windows

package games

// Look sees nothing: games are recognised on Windows and Linux only.
func Look() Snapshot { return Snapshot{} }
