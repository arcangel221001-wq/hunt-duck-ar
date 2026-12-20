//go:build windows

package main

import (
	"testing"
	"unsafe"
)

func TestFlashInfoSize(t *testing.T) {
	want := uintptr(32) // 64 bits
	if unsafe.Sizeof(uintptr(0)) == 4 {
		want = 20
	}
	if got := unsafe.Sizeof(flashInfo{}); got != want {
		t.Fatalf("FLASHWINFO mide %d, debía medir %d", got, want)
	}
}
