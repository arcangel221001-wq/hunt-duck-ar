//go:build !windows && !linux

package usbdriver

// Check: macOS no necesita controlador para adb.
func Check() State { return State{} }

// Install no hace falta en este sistema.
func Install(Options) error { return ErrNotNeeded }

// Uninstall no hace falta en este sistema.
func Uninstall(Options) error { return ErrNotNeeded }

// AdminMain solo existe en Windows.
func AdminMain([]string) int { return 2 }
