//go:build !windows

package firewall

import "errors"

// Check solo revisa algo en Windows; en los demás sistemas no hay nada que hacer.
func Check(exe string) (Result, error) { return Result{}, nil }

// Allow solo existe en Windows.
func Allow(exe string) error { return errors.New("solo se puede en Windows") }
