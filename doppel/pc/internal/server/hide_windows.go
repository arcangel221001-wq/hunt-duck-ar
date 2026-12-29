//go:build windows

package server

import (
	"os/exec"
	"syscall"
)

// hideWindow evita que adb abra una ventana de consola propia.
func hideWindow(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000} // CREATE_NO_WINDOW
}
