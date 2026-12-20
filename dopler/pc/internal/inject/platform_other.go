//go:build !windows && !linux && !(darwin && cgo)

package inject

import (
	"fmt"
	"runtime"
)

// NewNative no está disponible en este sistema; usa --simular para probar.
func NewNative() (Platform, error) {
	return nil, fmt.Errorf("Dopler no sabe controlar %s/%s todavía (en macOS compílalo con CGO_ENABLED=1)", runtime.GOOS, runtime.GOARCH)
}
