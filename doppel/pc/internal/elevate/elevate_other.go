//go:build !windows

package elevate

import (
	"errors"
	"os"
	"time"
)

// Run solo existe en Windows.
func Run(file, params string, timeout time.Duration) (uint32, error) {
	return 0, errors.New("solo en Windows")
}

// IsElevated dice si el proceso corre como root.
func IsElevated() bool { return os.Geteuid() == 0 }
