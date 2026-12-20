//go:build !windows

package main

// prepareConsole solo hace falta en Windows.
func prepareConsole() {}

// callAttention solo hace algo en Windows (el aviso sonoro va en el texto).
func callAttention() {}
