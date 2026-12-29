//go:build !windows && !linux && !darwin

package autostart

// Get: sin inicio automático en este sistema.
func Get() Status { return Status{} }

// Enable no hace nada en este sistema.
func Enable(exe string) error { return ErrUnsupported }

// Disable no hace nada en este sistema.
func Disable() error { return nil }

// GetOld: sin inicio automático en este sistema.
func GetOld() Status { return Status{} }

// DisableOld no hace nada en este sistema.
func DisableOld() error { return nil }
