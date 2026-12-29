//go:build windows

package usbdriver

import (
	"bytes"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"
	"testing"
	"time"
	"unsafe"

	"doppel/internal/elevate"
	"doppel/internal/swdevice"
)

var (
	procSetupOpenInfFileW    = setupapi.NewProc("SetupOpenInfFileW")
	procSetupCloseInfFile    = setupapi.NewProc("SetupCloseInfFile")
	procSetupFindFirstLineW  = setupapi.NewProc("SetupFindFirstLineW")
	procSetupGetStringFieldW = setupapi.NewProc("SetupGetStringFieldW")
)

type infContext struct {
	Inf, CurrentInf uintptr
	Section, Line   uint32
}

// Windows lee el INF (sintaxis, UTF-16 y acentos) igual que al instalarlo.
func TestINFParsesWithSetupAPI(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, InfName)
	if err := os.WriteFile(path, INF(), 0o600); err != nil {
		t.Fatal(err)
	}
	p, _ := syscall.UTF16PtrFromString(path)
	var errLine uint32
	const infStyleWin4 = 2
	h, _, e := procSetupOpenInfFileW.Call(uintptr(unsafe.Pointer(p)), 0, infStyleWin4, uintptr(unsafe.Pointer(&errLine)))
	if h == 0 || h == ^uintptr(0) {
		t.Fatalf("Windows no pudo leer el INF (línea %d): %v", errLine, e)
	}
	defer procSetupCloseInfFile.Call(h)
	get := func(section, key string) string {
		t.Helper()
		s, _ := syscall.UTF16PtrFromString(section)
		k, _ := syscall.UTF16PtrFromString(key)
		var ctx infContext
		if r, _, e := procSetupFindFirstLineW.Call(h, uintptr(unsafe.Pointer(s)), uintptr(unsafe.Pointer(k)), uintptr(unsafe.Pointer(&ctx))); r == 0 {
			t.Fatalf("[%s] %s: %v", section, key, e)
		}
		buf := make([]uint16, 512)
		var need uint32
		if r, _, e := procSetupGetStringFieldW.Call(uintptr(unsafe.Pointer(&ctx)), 1, uintptr(unsafe.Pointer(&buf[0])), uintptr(len(buf)), uintptr(unsafe.Pointer(&need))); r == 0 {
			t.Fatalf("[%s] %s: %v", section, key, e)
		}
		return syscall.UTF16ToString(buf)
	}
	if got := get("Version", "Provider"); got != "Doppel" {
		t.Errorf("Provider = %q", got)
	}
	if got := get("Version", "CatalogFile"); got != CatName {
		t.Errorf("CatalogFile = %q", got)
	}
	if got := get("Strings", "Dispositivo"); got != DeviceName {
		t.Errorf("nombre = %q, se esperaba %q", got, DeviceName)
	}
	if got := get("Doppel_Install", "Needs"); got != "WINUSB.NT" {
		t.Errorf("Needs = %q", got)
	}
}

// buildSignedPackage arma el paquete en dir sin instalarlo (no necesita permiso
// de administrador): INF, catálogo de Windows y firma.
func buildSignedPackage(t *testing.T, dir string) (catPath string, s *Signer) {
	t.Helper()
	inf := INF()
	infPath := filepath.Join(dir, InfName)
	catPath = filepath.Join(dir, CatName)
	cdfPath := filepath.Join(dir, "doppel_usb.cdf")
	if err := os.WriteFile(infPath, inf, 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(cdfPath, []byte(CDF(catPath, infPath)), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := makeCatalog(cdfPath); err != nil {
		t.Fatalf("catálogo: %v", err)
	}
	cat, err := os.ReadFile(catPath)
	if err != nil {
		t.Fatal(err)
	}
	digests, err := catalogDigests(cat)
	sum := sha256.Sum256(inf)
	t.Logf("catálogo de Windows: %d bytes, resúmenes %x, con el SHA-256 del INF: %v", len(cat), digests, bytes.Contains(cat, sum[:]))
	t.Logf("catálogo (base64): %s", base64.StdEncoding.EncodeToString(cat))
	if err := checkCatalogOnly(cat, inf); err != nil {
		t.Fatalf("catálogo inesperado: %v", err)
	}
	s, err = NewSigner(time.Now())
	if err != nil {
		t.Fatal(err)
	}
	signed, err := s.SignCatalog(cat)
	s.Forget()
	if err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(catPath, signed, 0o600); err != nil {
		t.Fatal(err)
	}
	return catPath, s
}

// signatureStatus pregunta a Windows qué le parece la firma del catálogo.
func signatureStatus(t *testing.T, path string) (status, message string) {
	t.Helper()
	script := "$s = Get-AuthenticodeSignature -LiteralPath '" + strings.ReplaceAll(path, "'", "''") + "'; " +
		"[Console]::OutputEncoding = [Text.Encoding]::UTF8; " +
		"Write-Output $s.Status; Write-Output $s.StatusMessage; Write-Output $s.SignerCertificate.Subject"
	cmd := exec.Command("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
	// Si las pruebas corren desde PowerShell 7 (como en GitHub Actions), su
	// PSModulePath hace que Windows PowerShell intente cargar los módulos de
	// la 7 y no encuentre Get-AuthenticodeSignature.
	for _, kv := range os.Environ() {
		if !strings.HasPrefix(strings.ToUpper(kv), "PSMODULEPATH=") {
			cmd.Env = append(cmd.Env, kv)
		}
	}
	out, err := cmd.CombinedOutput()
	if err != nil {
		t.Fatalf("Get-AuthenticodeSignature: %v\n%s", err, out)
	}
	lines := strings.Split(strings.TrimSpace(string(out)), "\n")
	for len(lines) < 3 {
		lines = append(lines, "")
	}
	t.Logf("firma según Windows: %s · %s · %s", strings.TrimSpace(lines[0]), strings.TrimSpace(lines[1]), strings.TrimSpace(lines[2]))
	if !strings.Contains(lines[2], "controlador USB") {
		t.Errorf("Windows no encontró el certificado de Doppel en la firma")
	}
	return strings.TrimSpace(lines[0]), strings.TrimSpace(lines[1])
}

// El catálogo lo hace Windows y la firma Doppel: Windows debe leer la firma y
// encontrarla correcta (sin confiar todavía en su certificado).
func TestMakeCatalogAndSign(t *testing.T) {
	catPath, _ := buildSignedPackage(t, t.TempDir())
	status, msg := signatureStatus(t, catPath)
	switch status {
	case "HashMismatch", "NotSigned", "NotSupportedFileFormat", "Incompatible":
		t.Fatalf("Windows rechazó la firma: %s (%s)", status, msg)
	}
}

// waitDriver espera a que Windows termine de elegir el controlador de un
// dispositivo (o a que sea el que se espera).
func waitDriver(instanceID, want string, within time.Duration) (inf string, status, problem uint32) {
	deadline := time.Now().Add(within)
	settled := 0
	for time.Now().Before(deadline) {
		inf, status, problem = swdevice.DriverOf(instanceID)
		if want != "" && strings.EqualFold(inf, want) {
			return
		}
		// Sin un controlador esperado: listo cuando ya tiene uno o Windows
		// dice que no encontró ninguno (problema 28), varias veces seguidas.
		if want == "" && (inf != "" || problem == 28) {
			if settled++; settled >= 6 {
				return
			}
		}
		time.Sleep(500 * time.Millisecond)
	}
	return
}

// Prueba real (runner de GitHub, con permiso de administrador): con una
// «tableta» de software ya conectada (con los identificadores de una tableta
// Samsung de verdad), instala el controlador y comprueba que Windows se lo
// pone a la tableta sin preguntar nada, en lugar de lo que tuviera (nada, o
// el controlador de depuración USB que traen los Windows 11 más nuevos);
// después lo quita todo.
func TestRealDriverInstall(t *testing.T) {
	if os.Getenv("DOPPEL_REAL_DRIVER") == "" {
		t.Skip("prueba real: DOPPEL_REAL_DRIVER=1 (instala un controlador en esta PC)")
	}
	if !elevate.IsElevated() {
		t.Skip("hace falta permiso de administrador")
	}
	if err := adminUninstall(); err != nil {
		t.Fatalf("limpieza previa: %v", err)
	}
	if !swdevice.Supported() {
		t.Skip("sin SwDeviceCreate")
	}
	for _, line := range swdevice.INFLines("winusb.inf", "class_ff", "f72fe0d4", "adb", "DriverVer") {
		t.Logf("winusb.inf de Windows: %s", line)
	}
	dev, err := swdevice.Create("DoppelPrueba", "0001", "Tableta de prueba de Doppel",
		[]string{`USB\VID_04E8&PID_6860&REV_0400&MI_01`, `USB\VID_04E8&PID_6860&MI_01`},
		[]string{ADBCompatibleID, `USB\Class_ff&SubClass_42`, `USB\Class_ff`}, true)
	if err != nil {
		t.Fatal(err)
	}
	defer dev.Close()
	t.Logf("dispositivo de prueba: %s", dev.InstanceID)
	before, status, problem := waitDriver(dev.InstanceID, "", time.Minute)
	t.Logf("antes de instalar, Windows le puso: %q (elegido por %q) · estado 0x%X · problema %d", before, swdevice.MatchingID(dev.InstanceID), status, problem)

	if err := adminInstall(); err != nil {
		t.Fatalf("instalar: %v (código 0x%08X)", err, ExitCode(err))
	}
	st := Check()
	t.Logf("instalado: %+v", st)
	if !st.Installed {
		t.Fatal("el paquete no quedó en el almacén de controladores")
	}
	for _, store := range []string{"Root", "TrustedPublisher"} {
		if n, err := countCerts(store); err != nil || n != 1 {
			t.Errorf("certificados de Doppel en %s: %d (%v)", store, n, err)
		}
	}
	cats, _ := filepath.Glob(filepath.Join(windowsDir(), "System32", "DriverStore", "FileRepository", "doppel_usb.inf_*", CatName))
	if len(cats) == 0 {
		t.Error("no se encontró el catálogo en el almacén de controladores")
	} else if status, msg := signatureStatus(t, cats[0]); status != "Valid" {
		t.Errorf("la firma del paquete instalado no es válida: %s (%s)", status, msg)
	}

	// La tableta que ya estaba conectada pasa al controlador de Doppel.
	inf, status, problem := waitDriver(dev.InstanceID, st.Where, 2*time.Minute)
	t.Logf("después de instalar: %q (elegido por %q) · estado 0x%X · problema %d (WinUSB no arranca en un dispositivo que no es USB: es normal)", inf, swdevice.MatchingID(dev.InstanceID), status, problem)
	if !strings.EqualFold(inf, st.Where) {
		t.Errorf("Windows no le puso el controlador de Doppel (%s) a la tableta conectada", st.Where)
	}
	dev.Close()

	// Y una tableta que se conecta después también lo recibe.
	dev2, err := swdevice.Create("DoppelPrueba", "0002", "Otra tableta de prueba de Doppel",
		[]string{`USB\VID_2717&PID_FF48&MI_01`}, []string{ADBCompatibleID, `USB\Class_ff&SubClass_42`, `USB\Class_ff`}, true)
	if err != nil {
		t.Fatal(err)
	}
	inf, status, problem = waitDriver(dev2.InstanceID, st.Where, 2*time.Minute)
	t.Logf("tableta conectada después: %q · estado 0x%X · problema %d", inf, status, problem)
	dev2.Close()
	if !strings.EqualFold(inf, st.Where) {
		t.Errorf("Windows no le puso el controlador de Doppel (%s) a la tableta nueva", st.Where)
	}

	if err := adminUninstall(); err != nil {
		t.Fatalf("quitar: %v", err)
	}
	if st := Check(); st.Installed {
		t.Errorf("el controlador sigue instalado: %+v", st)
	}
	for _, store := range []string{"Root", "TrustedPublisher"} {
		if n, err := countCerts(store); err != nil || n != 0 {
			t.Errorf("quedaron certificados de Doppel en %s: %d (%v)", store, n, err)
		}
	}
}

// waitProvider espera a que el controlador del dispositivo sea de want, y
// dice de quién es al final.
func waitProvider(instanceID, want string, within time.Duration) string {
	deadline := time.Now().Add(within)
	for {
		p := swdevice.DriverProviderOf(instanceID)
		if p == want || time.Now().After(deadline) {
			return p
		}
		time.Sleep(500 * time.Millisecond)
	}
}

// countCertsNamed cuenta los certificados con ese nombre en un almacén de la PC.
func countCertsNamed(t *testing.T, store, name string) int {
	t.Helper()
	h, err := openMachineStore(store, true)
	if err != nil {
		t.Fatal(err)
	}
	defer syscall.CertCloseStore(h, 0)
	n := 0
	var ctx *syscall.CertContext
	for {
		if ctx, _ = syscall.CertEnumCertificatesInStore(h, ctx); ctx == nil {
			return n
		}
		if c, err := x509.ParseCertificate(unsafe.Slice(ctx.EncodedCert, ctx.Length)); err == nil && c.Subject.CommonName == name {
			n++
		}
	}
}

// Prueba real (runner de GitHub): el controlador que instala Dopler 1.3.0 (el
// nombre anterior de Doppel, con su programa publicado) cuenta como
// instalado; el de Doppel lo reemplaza, también en una tableta conectada, y
// no queda nada de Dopler.
func TestRealReplacesOldDriver(t *testing.T) {
	old := os.Getenv("DOPPEL_REAL_OLD")
	if old == "" || os.Getenv("DOPPEL_REAL_DRIVER") == "" {
		t.Skip("prueba real: DOPPEL_REAL_OLD=<dopler.exe 1.3.0> y DOPPEL_REAL_DRIVER=1 (instala controladores en esta PC)")
	}
	if !elevate.IsElevated() {
		t.Skip("hace falta permiso de administrador")
	}
	if err := adminUninstall(); err != nil {
		t.Fatalf("limpieza previa: %v", err)
	}
	t.Cleanup(func() { _ = adminUninstall() })

	cmd := exec.Command(old, "--instalar-controlador")
	cmd.Stdin = strings.NewReader("\n")
	out, err := cmd.CombinedOutput()
	t.Logf("Dopler --instalar-controlador:\n%s", out)
	if err != nil {
		t.Fatalf("Dopler no instaló su controlador: %v", err)
	}
	st := Check()
	if !st.Installed || !st.Old {
		t.Fatalf("con el controlador de Dopler: %+v", st)
	}
	for _, store := range []string{"Root", "TrustedPublisher"} {
		if n := countCertsNamed(t, store, OldCertName); n != 1 {
			t.Fatalf("certificados de Dopler en %s: %d", store, n)
		}
	}
	var dev *swdevice.Device
	if swdevice.Supported() {
		dev, err = swdevice.Create("DoppelPrueba", "0004", "Tableta con el controlador de Dopler",
			[]string{`USB\VID_04E8&PID_6860&REV_0400&MI_01`, `USB\VID_04E8&PID_6860&MI_01`},
			[]string{ADBCompatibleID, `USB\Class_ff&SubClass_42`, `USB\Class_ff`}, true)
		if err != nil {
			t.Fatal(err)
		}
		defer dev.Close()
		inf, _, _ := waitDriver(dev.InstanceID, st.Where, 2*time.Minute)
		prov := waitProvider(dev.InstanceID, "Dopler", time.Minute)
		t.Logf("con el de Dopler (%s), la tableta de prueba usa %q, de %q", st.Where, inf, prov)
		if !strings.EqualFold(inf, st.Where) || prov != "Dopler" {
			t.Errorf("la tableta de prueba no tomó el controlador de Dopler")
		}
	}

	if err := adminInstall(); err != nil {
		t.Fatalf("instalar el de Doppel: %v (código 0x%08X)", err, ExitCode(err))
	}
	infs, _ := findOEMInfs()
	if len(infs) != 1 || infs[0].old {
		t.Fatalf("en el almacén quedó %+v (se esperaba solo el de Doppel)", infs)
	}
	if st := Check(); !st.Installed || st.Old || st.Where != infs[0].name {
		t.Fatalf("con el de Doppel: %+v", st)
	}
	for _, store := range []string{"Root", "TrustedPublisher"} {
		if n := countCertsNamed(t, store, OldCertName); n != 0 {
			t.Errorf("quedaron %d certificados de Dopler en %s", n, store)
		}
		if n := countCertsNamed(t, store, CertName); n != 1 {
			t.Errorf("certificados de Doppel en %s: %d", store, n)
		}
	}
	if dev != nil {
		// Windows puede volver a usar el mismo oemNN.inf: lo que cuenta es de
		// quién es el controlador que tiene ahora.
		inf, _, _ := waitDriver(dev.InstanceID, infs[0].name, 2*time.Minute)
		prov := waitProvider(dev.InstanceID, "Doppel", 2*time.Minute)
		t.Logf("con el de Doppel (%s), la tableta de prueba usa %q, de %q", infs[0].name, inf, prov)
		if !strings.EqualFold(inf, infs[0].name) || prov != "Doppel" {
			t.Errorf("la tableta de prueba no pasó al controlador de Doppel")
		}
	}
	if err := adminUninstall(); err != nil {
		t.Fatalf("quitar: %v", err)
	}
	if st := Check(); st.Installed {
		t.Errorf("sigue instalado: %+v", st)
	}
}

func TestExitCodes(t *testing.T) {
	if ExitCode(nil) != 0 {
		t.Fatal("sin error debe ser 0")
	}
	if c := ExitCode(syscall.Errno(0xE0000247)); c != 0xE0000247 {
		t.Fatalf("error de Windows: 0x%X", c)
	}
	if c := ExitCode(step(exitSign, os.ErrInvalid)); c != exitSign {
		t.Fatalf("paso: 0x%X", c)
	}
	if describeExit(0) != nil || describeExit(errorSuccessRebootRequired) != nil {
		t.Fatal("0 y 3010 son éxito")
	}
	if err := describeExit(exitNotElevated); err != elevate.ErrCanceled {
		t.Fatalf("sin permiso: %v", err)
	}
	if err := describeExit(0x800B0109); err == nil || !strings.Contains(err.Error(), "0x800B0109") {
		t.Fatalf("error de Windows: %v", err)
	}
}
