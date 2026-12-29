//go:build !linux && !windows

package main

import "syscall"

func dupStderr(fd int) error { return syscall.Dup2(fd, 2) }
