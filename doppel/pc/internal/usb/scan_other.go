//go:build !windows && !linux

package usb

import "context"

// Scan: en macOS adb ve las tabletas sin controladores ni permisos, así que
// no hace falta revisar nada aparte.
func Scan() ([]Device, error) { return nil, nil }

// Watch no hace nada en este sistema.
func Watch(ctx context.Context, changed func()) error {
	<-ctx.Done()
	return nil
}
