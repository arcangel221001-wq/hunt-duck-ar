package autostart

import (
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"testing"
)

var tricky = []string{
	"/usr/local/bin/doppel",
	"/home/ana/Descargas/doppel linux (1)",
	`/home/o'neil/$HOME/a"b\c%d/doppel`,
	"/opt/Doppel/doppel-linux-amd64",
	`C:\Users\Ana María\Descargas\doppel-windows-amd64 (1).exe`,
}

func TestDesktopRoundTrip(t *testing.T) {
	for _, exe := range tricky {
		e := desktopEntry(exe)
		if got := desktopExec(e); got != exe {
			t.Errorf("%q → %q\n%s", exe, got, e)
		}
		if !strings.Contains(e, " "+BackgroundFlag+"\n") {
			t.Errorf("falta %s: %s", BackgroundFlag, e)
		}
	}
	if got := desktopQuote("/usr/bin/doppel"); got != "/usr/bin/doppel" {
		t.Errorf("sin comillas de más: %q", got)
	}
	if got := desktopQuote("/a b/doppel"); got != `"/a b/doppel"` {
		t.Errorf("con espacio: %q", got)
	}
	if got := desktopQuote(`/a$b`); got != `"/a\\$b"` {
		t.Errorf("con $: %q", got)
	}
}

// La línea Exec, interpretada como lo hacen los escritorios (primero el
// texto, después las comillas como en un shell), da el programa.
func TestDesktopExecLikeAShell(t *testing.T) {
	if runtime.GOOS == "windows" {
		t.Skip("sin sh")
	}
	for _, exe := range tricky {
		line := strings.TrimPrefix(strings.Split(desktopEntry(exe), "\n")[4], "Exec=")
		line = strings.ReplaceAll(line, `\\`, `\`) // texto del .desktop
		line = strings.ReplaceAll(line, "%%", "%") // códigos de campo
		out, err := exec.Command("sh", "-c", `printf '%s\n' `+line).Output()
		if err != nil {
			t.Fatal(err)
		}
		args := strings.Split(strings.TrimSuffix(string(out), "\n"), "\n")
		if len(args) != 2 || args[0] != exe || args[1] != BackgroundFlag {
			t.Errorf("%q → %q", exe, args)
		}
	}
}

func TestLaunchAgentRoundTrip(t *testing.T) {
	for _, exe := range append(tricky, "/Applications/Doppel & Co/<doppel>") {
		p := launchAgent(exe)
		if got := launchAgentExe(p); got != exe {
			t.Errorf("%q → %q", exe, got)
		}
	}
	if !strings.Contains(launchAgent("/x"), "<key>RunAtLoad</key>\n\t<true/>") {
		t.Error("falta RunAtLoad")
	}
}

func TestPlistIsValidXML(t *testing.T) {
	lint, err := exec.LookPath("xmllint")
	if err != nil {
		t.Skip("sin xmllint")
	}
	p := filepath.Join(t.TempDir(), "a.plist")
	if err := os.WriteFile(p, []byte(launchAgent(`/Apps/Doppel & "Co"/<x>`)), 0o644); err != nil {
		t.Fatal(err)
	}
	if out, err := exec.Command(lint, "--noout", "--nonet", p).CombinedOutput(); err != nil {
		t.Fatalf("%v\n%s", err, out)
	}
}

func TestRunValue(t *testing.T) {
	for _, exe := range tricky {
		if strings.Contains(exe, `"`) {
			continue // Windows no deja usar " en los nombres de archivo
		}
		if got := runValueExe(runValue(exe)); got != exe {
			t.Errorf("%q → %q", exe, got)
		}
	}
	if got := runValueExe(`C:\doppel.exe --segundo-plano`); got != `C:\doppel.exe` {
		t.Errorf("sin comillas: %q", got)
	}
}
