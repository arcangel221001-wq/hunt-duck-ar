//go:build linux

package usb

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"
)

// sysRoot y devRoot se cambian en las pruebas.
var (
	sysRoot = "/sys/bus/usb/devices"
	devRoot = "/dev/bus/usb"
)

func readAttr(dir, name string) string {
	b, err := os.ReadFile(filepath.Join(dir, name))
	if err != nil {
		return ""
	}
	return strings.TrimSpace(string(b))
}

func readHex(dir, name string) (uint64, bool) {
	v, err := strconv.ParseUint(readAttr(dir, name), 16, 16)
	return v, err == nil
}

// Scan lee los dispositivos USB de /sys: los que tienen depuración USB
// (clase ff, subclase 42, protocolo 1) o transferencia de archivos.
func Scan() ([]Device, error) {
	entries, err := os.ReadDir(sysRoot)
	if err != nil {
		return nil, err
	}
	var out []Device
	for _, e := range entries {
		name := e.Name()
		if strings.Contains(name, ":") || strings.HasPrefix(name, "usb") {
			continue // interfaces y concentradores raíz
		}
		dir := filepath.Join(sysRoot, name)
		vid, ok1 := readHex(dir, "idVendor")
		pid, ok2 := readHex(dir, "idProduct")
		if !ok1 || !ok2 {
			continue
		}
		d := Device{VID: uint16(vid), PID: uint16(pid), Product: readAttr(dir, "product")}
		ifaces, _ := filepath.Glob(filepath.Join(sysRoot, name+":*"))
		for _, it := range ifaces {
			class, _ := readHex(it, "bInterfaceClass")
			sub, _ := readHex(it, "bInterfaceSubClass")
			proto, _ := readHex(it, "bInterfaceProtocol")
			switch {
			case class == 0xff && sub == 0x42 && proto == 0x01:
				d.ADB = true
			case class == 0x06 && sub == 0x01 && proto == 0x01:
				d.MTP = true
			}
		}
		if !d.ADB && !d.MTP {
			continue
		}
		bus, _ := strconv.Atoi(readAttr(dir, "busnum"))
		dev, _ := strconv.Atoi(readAttr(dir, "devnum"))
		// El número de dispositivo cambia en cada conexión: así una
		// reconexión cuenta como dispositivo nuevo.
		d.ID = fmt.Sprintf("%s#%d", name, dev)
		if d.ADB {
			node := filepath.Join(devRoot, fmt.Sprintf("%03d", bus), fmt.Sprintf("%03d", dev))
			switch err := syscall.Access(node, 0x4|0x2); { // R_OK | W_OK
			case err == nil:
				d.State = StateReady
			case errors.Is(err, syscall.ENOENT):
				d.State = StateInstalling // udev todavía no creó el nodo
			default:
				d.State = StateNoAccess
			}
		}
		out = append(out, d)
	}
	return out, nil
}

// Watch escucha los avisos del kernel (uevents) y llama a changed cuando
// cambia algo USB; si no puede (por ejemplo, en un contenedor), revisa cada
// pocos segundos.
func Watch(ctx context.Context, changed func()) error {
	fd, err := syscall.Socket(syscall.AF_NETLINK, syscall.SOCK_DGRAM|syscall.SOCK_CLOEXEC, syscall.NETLINK_KOBJECT_UEVENT)
	if err == nil {
		defer syscall.Close(fd)
		err = syscall.Bind(fd, &syscall.SockaddrNetlink{Family: syscall.AF_NETLINK, Groups: 1})
	}
	if err == nil {
		tv := syscall.Timeval{Sec: 1}
		err = syscall.SetsockoptTimeval(fd, syscall.SOL_SOCKET, syscall.SO_RCVTIMEO, &tv)
	}
	if err != nil {
		return poll(ctx, changed)
	}
	buf := make([]byte, 64<<10)
	for ctx.Err() == nil {
		n, _, err := syscall.Recvfrom(fd, buf, 0)
		switch {
		case err == syscall.EAGAIN || err == syscall.EINTR:
			continue
		case err != nil:
			return poll(ctx, changed)
		}
		if isUSBEvent(buf[:n]) {
			changed()
		}
	}
	return nil
}

// isUSBEvent reconoce un uevent del kernel del subsistema usb.
func isUSBEvent(msg []byte) bool {
	return bytes.Contains(msg, []byte("\x00SUBSYSTEM=usb\x00"))
}

func poll(ctx context.Context, changed func()) error {
	t := time.NewTicker(3 * time.Second)
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return nil
		case <-t.C:
			changed()
		}
	}
}
