//go:build !windows

package screen

// Open no está disponible fuera de Windows (por ahora).
func Open(r Rect) (Source, error) { return nil, ErrUnsupported }

// Supported dice si esta PC puede enviar su pantalla.
func Supported() bool { return false }
