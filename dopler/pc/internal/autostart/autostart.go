// Package autostart hace que Dopler se abra solo, en segundo plano, al
// iniciar sesión en la PC: así está listo para cuando se conecte la tableta.
//
//   - Windows: valor «Dopler» en HKCU\Software\Microsoft\Windows\CurrentVersion\Run.
//   - Linux: ~/.config/autostart/dopler.desktop (GNOME, KDE, XFCE...).
//   - macOS: ~/Library/LaunchAgents/com.dopler.pc.plist.
//
// Todo queda en la cuenta de la persona: no hace falta permiso de administrador.
package autostart

import (
	"errors"
	"strings"
)

// BackgroundFlag es la opción con la que se abre Dopler al iniciar sesión.
const BackgroundFlag = "--segundo-plano"

// Status dice si Dopler se abre al iniciar sesión.
type Status struct {
	Supported bool
	Enabled   bool
	Exe       string // programa que se abre (puede ser otra copia de Dopler)
	Where     string // dónde está guardado, para los mensajes
}

// ErrUnsupported: este sistema no tiene inicio automático.
var ErrUnsupported = errors.New("este sistema no tiene inicio automático")

// desktopQuote cita un argumento para la línea Exec de un archivo .desktop
// (especificación de freedesktop.org): entre comillas si hace falta, con \
// delante de " ` $ y \, después se duplican las \ (por ser un valor de
// texto) y los % (que serían códigos de campo).
func desktopQuote(arg string) string {
	const reserved = " \t\n\"'\\><~|&;$*?#()`"
	if arg != "" && !strings.ContainsAny(arg, reserved) {
		return strings.ReplaceAll(arg, "%", "%%")
	}
	var b strings.Builder
	b.WriteByte('"')
	for _, r := range arg {
		switch r {
		case '"', '`', '$', '\\':
			b.WriteByte('\\')
		}
		b.WriteRune(r)
	}
	b.WriteByte('"')
	s := strings.ReplaceAll(b.String(), `\`, `\\`)
	return strings.ReplaceAll(s, "%", "%%")
}

// desktopEntry es el archivo de inicio automático de Linux.
func desktopEntry(exe string) string {
	return strings.Join([]string{
		"[Desktop Entry]",
		"Type=Application",
		"Name=Dopler",
		"Comment=Tableta de dibujo: detecta la tableta al conectarla",
		"Exec=" + desktopQuote(exe) + " " + BackgroundFlag,
		"Terminal=false",
		"NoDisplay=true",
		"X-GNOME-Autostart-enabled=true",
		"",
	}, "\n")
}

// desktopExec lee el programa de una línea Exec escrita por desktopEntry.
func desktopExec(entry string) string {
	for _, line := range strings.Split(entry, "\n") {
		if !strings.HasPrefix(line, "Exec=") {
			continue
		}
		v := strings.ReplaceAll(strings.TrimPrefix(line, "Exec="), "%%", "%")
		v = strings.ReplaceAll(v, `\\`, `\`)
		if !strings.HasPrefix(v, `"`) {
			exe, _, _ := strings.Cut(v, " ")
			return exe
		}
		var b strings.Builder
		for i := 1; i < len(v); i++ {
			switch c := v[i]; {
			case c == '\\' && i+1 < len(v):
				i++
				b.WriteByte(v[i])
			case c == '"':
				return b.String()
			default:
				b.WriteByte(c)
			}
		}
		return b.String()
	}
	return ""
}

func xmlEscape(s string) string {
	return strings.NewReplacer("&", "&amp;", "<", "&lt;", ">", "&gt;", `"`, "&quot;", "'", "&apos;").Replace(s)
}

// launchAgent es el archivo de inicio automático de macOS.
func launchAgent(exe string) string {
	return `<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>Label</key>
	<string>com.dopler.pc</string>
	<key>ProgramArguments</key>
	<array>
		<string>` + xmlEscape(exe) + `</string>
		<string>` + BackgroundFlag + `</string>
	</array>
	<key>RunAtLoad</key>
	<true/>
	<key>ProcessType</key>
	<string>Interactive</string>
</dict>
</plist>
`
}

// launchAgentExe lee el programa de un archivo escrito por launchAgent.
func launchAgentExe(plist string) string {
	_, rest, ok := strings.Cut(plist, "<array>")
	if !ok {
		return ""
	}
	_, rest, ok = strings.Cut(rest, "<string>")
	if !ok {
		return ""
	}
	v, _, _ := strings.Cut(rest, "</string>")
	return strings.NewReplacer("&lt;", "<", "&gt;", ">", "&quot;", `"`, "&apos;", "'", "&amp;", "&").Replace(v)
}

// runValue es el valor del registro de Windows.
func runValue(exe string) string { return `"` + exe + `" ` + BackgroundFlag }

// runValueExe lee el programa del valor del registro.
func runValueExe(v string) string {
	v = strings.TrimSpace(v)
	if strings.HasPrefix(v, `"`) {
		exe, _, _ := strings.Cut(v[1:], `"`)
		return exe
	}
	exe, _, _ := strings.Cut(v, " ")
	return exe
}
