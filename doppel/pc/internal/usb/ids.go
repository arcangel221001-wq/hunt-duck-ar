package usb

import (
	"strconv"
	"strings"
	"unicode/utf16"
)

// parseInstanceID lee VID, PID y si es una interfaz (&MI_xx) de un
// identificador como USB\VID_04E8&PID_6860&MI_01\6&2A3B...&0&0001.
func parseInstanceID(id string) (vid, pid uint16, iface, ok bool) {
	up := strings.ToUpper(id)
	if !strings.HasPrefix(up, `USB\VID_`) {
		return 0, 0, false, false
	}
	parts := strings.SplitN(up[4:], `\`, 2)
	for _, f := range strings.Split(parts[0], "&") {
		switch {
		case strings.HasPrefix(f, "VID_") && len(f) == 8:
			v, err := strconv.ParseUint(f[4:], 16, 16)
			if err != nil {
				return 0, 0, false, false
			}
			vid = uint16(v)
		case strings.HasPrefix(f, "PID_") && len(f) == 8:
			v, err := strconv.ParseUint(f[4:], 16, 16)
			if err != nil {
				return 0, 0, false, false
			}
			pid = uint16(v)
		case strings.HasPrefix(f, "MI_"):
			iface = true
		}
	}
	return vid, pid, iface, vid != 0
}

// multiSZ separa una lista REG_MULTI_SZ.
func multiSZ(u []uint16) []string {
	var out []string
	start := 0
	for i, c := range u {
		if c == 0 {
			if i > start {
				out = append(out, string(utf16.Decode(u[start:i])))
			}
			start = i + 1
		}
	}
	if start < len(u) {
		out = append(out, string(utf16.Decode(u[start:])))
	}
	return out
}

func hasID(ids []string, want string) bool {
	for _, id := range ids {
		if strings.EqualFold(id, want) {
			return true
		}
	}
	return false
}
