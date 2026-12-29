package main

import "syscall"

func dupStderr(fd int) error { return syscall.Dup3(fd, 2, 0) }
