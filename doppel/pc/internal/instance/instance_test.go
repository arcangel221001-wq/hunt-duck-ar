package instance

import (
	"bufio"
	"errors"
	"fmt"
	"io"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"runtime"
	"strings"
	"syscall"
	"testing"
	"time"
)

// TestHelperProcess hace de «otro Doppel» en un proceso aparte.
func TestHelperProcess(t *testing.T) {
	spec := os.Getenv("DOPPEL_INSTANCE_HELPER")
	if spec == "" {
		return
	}
	mode, dir, _ := strings.Cut(spec, ",")
	if mode == "spawned" {
		_ = os.WriteFile(filepath.Join(dir, "spawned.txt"), []byte(fmt.Sprint(os.Getpid())), 0o600)
		os.Exit(0)
	}
	setTestNames(dir)
	// «dopler-...» hace de Dopler, el nombre anterior; «terco» no se cierra.
	if m, ok := strings.CutPrefix(mode, "dopler-"); ok {
		useOldNames()
		mode = m
	}
	stubborn := mode == "terco"
	if stubborn {
		mode = string(Background)
	}
	sig := make(chan os.Signal, 1)
	signal.Notify(sig, syscall.SIGTERM)
	l, err := Acquire(Options{Dir: dir, Mode: Mode(mode)})
	if err != nil {
		fmt.Println("error:", err)
		os.Exit(3)
	}
	fmt.Println("listo")
	stdin := make(chan struct{})
	go func() { _, _ = io.Copy(io.Discard, os.Stdin); close(stdin) }()
	for {
		select {
		case r := <-l.Requests:
			if r == Show {
				fmt.Println("mostrar")
				continue
			}
			if stubborn {
				fmt.Println("no me cierro")
				continue
			}
			fmt.Println("cerrar")
		case <-sig:
			if stubborn {
				fmt.Println("no me cierro")
				continue
			}
			fmt.Println("cerrar")
		case <-stdin:
			fmt.Println("fin")
		}
		l.Release()
		os.Exit(0)
	}
}

type helper struct {
	cmd   *exec.Cmd
	stdin io.WriteCloser
	lines chan string
}

func startHelper(t *testing.T, dir string, mode Mode) *helper {
	t.Helper()
	cmd := exec.Command(os.Args[0], "-test.run=^TestHelperProcess$")
	cmd.Env = append(os.Environ(), "DOPPEL_INSTANCE_HELPER="+string(mode)+","+dir)
	in, _ := cmd.StdinPipe()
	out, _ := cmd.StdoutPipe()
	if err := cmd.Start(); err != nil {
		t.Fatal(err)
	}
	h := &helper{cmd: cmd, stdin: in, lines: make(chan string, 16)}
	go func() {
		sc := bufio.NewScanner(out)
		for sc.Scan() {
			h.lines <- sc.Text()
		}
		close(h.lines)
	}()
	t.Cleanup(func() {
		in.Close()
		done := make(chan struct{})
		go func() { _ = cmd.Wait(); close(done) }()
		select {
		case <-done:
		case <-time.After(5 * time.Second):
			_ = cmd.Process.Kill()
		}
	})
	h.expect(t, "listo")
	return h
}

func (h *helper) expect(t *testing.T, want string) {
	t.Helper()
	select {
	case got, ok := <-h.lines:
		if !ok || got != want {
			t.Fatalf("el otro Doppel dijo %q (se esperaba %q)", got, want)
		}
	case <-time.After(10 * time.Second):
		t.Fatalf("el otro Doppel no dijo %q", want)
	}
}

func testDir(t *testing.T) string {
	dir := t.TempDir()
	setTestNames(dir)
	return dir
}

// Con la ventana abierta, otro Doppel en segundo plano no se abre, y otra
// ventana pide mostrar la que ya está.
func TestSecondInstanceRefused(t *testing.T) {
	dir := testDir(t)
	h := startHelper(t, dir, Window)

	_, err := Acquire(Options{Dir: dir, Mode: Background})
	var re *RunningError
	if !errors.As(err, &re) || re.Other.Mode != Window || re.Other.PID != h.cmd.Process.Pid {
		t.Fatalf("segundo plano con la ventana abierta: %v", err)
	}
	_, err = Acquire(Options{Dir: dir, Mode: Window, TakeOver: true})
	if !errors.As(err, &re) {
		t.Fatalf("otra ventana: %v", err)
	}
	if runtime.GOOS == "windows" {
		if !re.Shown {
			t.Fatal("no se pidió mostrar la ventana")
		}
		h.expect(t, "mostrar")
	}
}

func TestShowExisting(t *testing.T) {
	dir := testDir(t)
	if ShowExisting(dir) {
		t.Fatal("sin otro Doppel no hay nada que mostrar")
	}
	h := startHelper(t, dir, Window)
	got := ShowExisting(dir)
	if runtime.GOOS == "windows" {
		if !got {
			t.Fatal("no pidió mostrar la ventana abierta")
		}
		h.expect(t, "mostrar")
	} else if got {
		t.Fatal("en Linux y macOS no se puede mostrar otra terminal")
	}
	// El lugar sigue siendo del otro.
	if _, err := Acquire(Options{Dir: dir, Mode: Background}); err == nil {
		t.Fatal("ShowExisting dejó tomado el lugar")
	}
}

func TestShowExistingIgnoresBackground(t *testing.T) {
	dir := testDir(t)
	startHelper(t, dir, Background)
	if ShowExisting(dir) {
		t.Fatal("el de segundo plano no tiene ventana que mostrar")
	}
}

// La ventana toma el lugar del Doppel en segundo plano.
func TestWindowTakesOver(t *testing.T) {
	dir := testDir(t)
	h := startHelper(t, dir, Background)
	start := time.Now()
	l, err := Acquire(Options{Dir: dir, Mode: Window, TakeOver: true})
	if err != nil {
		t.Fatal(err)
	}
	defer l.Release()
	h.expect(t, "cerrar")
	t.Logf("tomó el lugar en %v", time.Since(start))
	b, _ := os.ReadFile(infoPath(dir))
	if o := parseInfo(string(b)); o.PID != os.Getpid() || o.Mode != Window {
		t.Fatalf("quién está: %+v", o)
	}
}

// Al cerrar la ventana, el de segundo plano espera a que se cierre del todo.
func TestBackgroundWaits(t *testing.T) {
	dir := testDir(t)
	h := startHelper(t, dir, Window)
	got := make(chan error, 1)
	go func() {
		l, err := Acquire(Options{Dir: dir, Mode: Background, Wait: 10 * time.Second})
		if err == nil {
			l.Release()
		}
		got <- err
	}()
	time.Sleep(500 * time.Millisecond)
	select {
	case err := <-got:
		t.Fatalf("no esperó: %v", err)
	default:
	}
	h.stdin.Close()
	h.expect(t, "fin")
	select {
	case err := <-got:
		if err != nil {
			t.Fatal(err)
		}
	case <-time.After(10 * time.Second):
		t.Fatal("no tomó el lugar")
	}
}

// Si el otro Doppel se cierra mal, su lugar queda libre igual.
func TestCrashedHolder(t *testing.T) {
	dir := testDir(t)
	h := startHelper(t, dir, Background)
	if err := h.cmd.Process.Kill(); err != nil {
		t.Fatal(err)
	}
	_ = h.cmd.Wait()
	l, err := Acquire(Options{Dir: dir, Mode: Background})
	if err != nil {
		t.Fatalf("tras cerrarse mal: %v", err)
	}
	l.Release()
}

func TestReleaseAndAcquireAgain(t *testing.T) {
	dir := testDir(t)
	for i := 0; i < 3; i++ {
		l, err := Acquire(Options{Dir: dir, Mode: Window})
		if err != nil {
			t.Fatalf("vuelta %d: %v", i, err)
		}
		l.Release()
	}
}

func TestSpawn(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("DOPPEL_INSTANCE_HELPER", "spawned,"+dir)
	if err := Spawn(os.Args[0], "-test.run=^TestHelperProcess$"); err != nil {
		t.Fatal(err)
	}
	deadline := time.Now().Add(10 * time.Second)
	for time.Now().Before(deadline) {
		if _, err := os.Stat(filepath.Join(dir, "spawned.txt")); err == nil {
			return
		}
		time.Sleep(50 * time.Millisecond)
	}
	t.Fatal("el proceso abierto aparte no corrió")
}

func TestParseInfo(t *testing.T) {
	if o := parseInfo("123 ventana\n"); o.PID != 123 || o.Mode != Window {
		t.Fatalf("%+v", o)
	}
	for _, bad := range []string{"", "x ventana", "-1 ventana", "12", "1 2 3"} {
		if o := parseInfo(bad); o.PID != 0 {
			t.Errorf("%q: %+v", bad, o)
		}
	}
}

// «Dopler», el nombre anterior de Doppel, se cierra al abrir Doppel; un
// Doppel abierto no se toca.
func TestCloseOld(t *testing.T) {
	dir := testDir(t)
	if open, err := CloseOld(dir, time.Second); open || err != nil {
		t.Fatalf("sin Dopler: %v %v", open, err)
	}
	cur := startHelper(t, dir, Background)
	if open, err := CloseOld(dir, time.Second); open || err != nil {
		t.Fatalf("con Doppel abierto: %v %v", open, err)
	}
	old := startHelper(t, dir, "dopler-"+Background)
	if open, err := CloseOld(dir, 10*time.Second); !open || err != nil {
		t.Fatalf("con Dopler abierto: %v %v", open, err)
	}
	old.expect(t, "cerrar")
	if open, err := CloseOld(dir, time.Second); open || err != nil {
		t.Fatalf("después de cerrarlo: %v %v", open, err)
	}
	select {
	case l := <-cur.lines:
		t.Fatalf("a Doppel le llegó %q", l)
	case <-time.After(300 * time.Millisecond):
	}
}

// Si Dopler no se cierra, se avisa a tiempo.
func TestCloseOldTimeout(t *testing.T) {
	dir := testDir(t)
	old := startHelper(t, dir, "dopler-terco")
	start := time.Now()
	open, err := CloseOld(dir, time.Second)
	if !open || !errors.Is(err, ErrOldStillOpen) {
		t.Fatalf("%v %v", open, err)
	}
	if d := time.Since(start); d > 5*time.Second {
		t.Fatalf("tardó %v", d)
	}
	old.expect(t, "no me cierro")
}
