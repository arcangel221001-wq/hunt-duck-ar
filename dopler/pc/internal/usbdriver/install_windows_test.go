//go:build windows

package usbdriver

import (
	"bytes"
	"crypto/sha256"
	"encoding/base64"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"
	"testing"
	"time"
	"unsafe"

	"dopler/internal/elevate"
)

var (
	procSetupOpenInfFileW    = setupapi.NewProc("SetupOpenInfFileW")
	procSetupCloseInfFile    = setupapi.NewProc("SetupCloseInfFile")
	procSetupFindFirstLineW  = setupapi.NewProc("SetupFindFirstLineW")
	procSetupGetStringFieldW = setupapi.NewProc("SetupGetStringFieldW")

	cfgmgr32                  = syscall.NewLazyDLL("cfgmgr32.dll")
	procSwDeviceCreate        = cfgmgr32.NewProc("SwDeviceCreate")
	procSwDeviceClose         = cfgmgr32.NewProc("SwDeviceClose")
	procCMLocateDevNodeW      = cfgmgr32.NewProc("CM_Locate_DevNodeW")
	procCMGetDevNodePropertyW = cfgmgr32.NewProc("CM_Get_DevNode_PropertyW")
	procCMGetDevNodeStatus    = cfgmgr32.NewProc("CM_Get_DevNode_Status")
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
	if got := get("Version", "Provider"); got != "Dopler" {
		t.Errorf("Provider = %q", got)
	}
	if got := get("Version", "CatalogFile"); got != CatName {
		t.Errorf("CatalogFile = %q", got)
	}
	if got := get("Strings", "Dispositivo"); got != DeviceName {
		t.Errorf("nombre = %q, se esperaba %q", got, DeviceName)
	}
	if got := get("Dopler_Install", "Needs"); got != "WINUSB.NT" {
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
	cdfPath := filepath.Join(dir, "dopler_usb.cdf")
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
		t.Errorf("Windows no encontró el certificado de Dopler en la firma")
	}
	return strings.TrimSpace(lines[0]), strings.TrimSpace(lines[1])
}

// El catálogo lo hace Windows y la firma Dopler: Windows debe leer la firma y
// encontrarla correcta (sin confiar todavía en su certificado).
func TestMakeCatalogAndSign(t *testing.T) {
	catPath, _ := buildSignedPackage(t, t.TempDir())
	status, msg := signatureStatus(t, catPath)
	switch status {
	case "HashMismatch", "NotSigned", "NotSupportedFileFormat", "Incompatible":
		t.Fatalf("Windows rechazó la firma: %s (%s)", status, msg)
	}
}

type swDeviceCreateInfo struct {
	CbSize            uint32
	InstanceID        *uint16
	HardwareIDs       *uint16
	CompatibleIDs     *uint16
	ContainerID       uintptr
	CapabilityFlags   uint32
	DeviceDescription *uint16
	DeviceLocation    *uint16
	SecurityDesc      uintptr
}

type devPropKey struct {
	Fmtid syscall.GUID
	Pid   uint32
}

var swCreated = make(chan string, 1)

func swCallback(h, hr, ctx uintptr, id *uint16) uintptr {
	if int32(hr) < 0 {
		swCreated <- ""
	} else {
		swCreated <- utf16PtrToString(id)
	}
	return 0
}

func multiSZ(items ...string) *uint16 {
	var u []uint16
	for _, it := range items {
		s, _ := syscall.UTF16FromString(it)
		u = append(u, s...)
	}
	u = append(u, 0)
	return &u[0]
}

// driverOf devuelve el INF instalado en un dispositivo y su estado.
func driverOf(instanceID string) (inf string, status, problem uint32) {
	id, _ := syscall.UTF16PtrFromString(instanceID)
	var inst uint32
	if r, _, _ := procCMLocateDevNodeW.Call(uintptr(unsafe.Pointer(&inst)), uintptr(unsafe.Pointer(id)), 0); r != 0 {
		return "", 0, 0
	}
	procCMGetDevNodeStatus.Call(uintptr(unsafe.Pointer(&status)), uintptr(unsafe.Pointer(&problem)), uintptr(inst), 0)
	// DEVPKEY_Device_DriverInfPath
	key := devPropKey{Fmtid: syscall.GUID{Data1: 0xa8b865dd, Data2: 0x2e3d, Data3: 0x4094, Data4: [8]byte{0xad, 0x97, 0xe5, 0x93, 0xa7, 0x0c, 0x75, 0xd6}}, Pid: 5}
	buf := make([]uint16, 260)
	size := uint32(len(buf) * 2)
	var typ uint32
	if r, _, _ := procCMGetDevNodePropertyW.Call(uintptr(inst), uintptr(unsafe.Pointer(&key)), uintptr(unsafe.Pointer(&typ)),
		uintptr(unsafe.Pointer(&buf[0])), uintptr(unsafe.Pointer(&size)), 0); r != 0 {
		return "", status, problem
	}
	return syscall.UTF16ToString(buf), status, problem
}

// Prueba real (runner de GitHub, con permiso de administrador): instala el
// controlador, crea un dispositivo de software con el identificador de la
// depuración USB de Android y comprueba que Windows le pone el controlador
// de Dopler sin preguntar nada; después lo quita todo.
func TestRealDriverInstall(t *testing.T) {
	if os.Getenv("DOPLER_REAL_DRIVER") == "" {
		t.Skip("prueba real: DOPLER_REAL_DRIVER=1 (instala un controlador en esta PC)")
	}
	if !elevate.IsElevated() {
		t.Skip("hace falta permiso de administrador")
	}
	if err := adminUninstall(); err != nil {
		t.Fatalf("limpieza previa: %v", err)
	}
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
			t.Errorf("certificados de Dopler en %s: %d (%v)", store, n, err)
		}
	}
	cats, _ := filepath.Glob(filepath.Join(windowsDir(), "System32", "DriverStore", "FileRepository", "dopler_usb.inf_*", CatName))
	if len(cats) == 0 {
		t.Error("no se encontró el catálogo en el almacén de controladores")
	} else if status, msg := signatureStatus(t, cats[0]); status != "Valid" {
		t.Errorf("la firma del paquete instalado no es válida: %s (%s)", status, msg)
	}

	// Una «tableta» de software con la interfaz de depuración USB.
	if err := procSwDeviceCreate.Find(); err != nil {
		t.Skipf("sin SwDeviceCreate: %v", err)
	}
	info := swDeviceCreateInfo{
		InstanceID:        multiSZ("0001"),
		HardwareIDs:       multiSZ(`DOPLER\PRUEBA_ADB`),
		CompatibleIDs:     multiSZ(ADBCompatibleID),
		CapabilityFlags:   1 | 2 | 8, // removible, instalación silenciosa, necesita controlador
		DeviceDescription: multiSZ("Tableta de prueba de Dopler"),
	}
	info.CbSize = uint32(unsafe.Sizeof(info))
	enum, _ := syscall.UTF16PtrFromString("DoplerPrueba")
	parent, _ := syscall.UTF16PtrFromString(`HTREE\ROOT\0`)
	var hsw uintptr
	hr, _, _ := procSwDeviceCreate.Call(uintptr(unsafe.Pointer(enum)), uintptr(unsafe.Pointer(parent)), uintptr(unsafe.Pointer(&info)),
		0, 0, syscall.NewCallback(swCallback), 0, uintptr(unsafe.Pointer(&hsw)))
	if int32(hr) < 0 {
		t.Fatalf("SwDeviceCreate: 0x%08X", uint32(hr))
	}
	var instanceID string
	select {
	case instanceID = <-swCreated:
	case <-time.After(60 * time.Second):
		t.Fatal("Windows no creó el dispositivo de prueba")
	}
	if instanceID == "" {
		t.Fatal("Windows no pudo crear el dispositivo de prueba")
	}
	t.Logf("dispositivo de prueba: %s", instanceID)
	deadline := time.Now().Add(2 * time.Minute)
	var inf string
	var status, problem uint32
	for time.Now().Before(deadline) {
		inf, status, problem = driverOf(instanceID)
		if strings.EqualFold(inf, st.Where) {
			break
		}
		time.Sleep(500 * time.Millisecond)
	}
	t.Logf("controlador del dispositivo: %q · estado 0x%X · problema %d (WinUSB no arranca en un dispositivo que no es USB: es normal)", inf, status, problem)
	procSwDeviceClose.Call(hsw)
	if !strings.EqualFold(inf, st.Where) {
		t.Errorf("Windows no le puso el controlador de Dopler (%s) al dispositivo", st.Where)
	}

	if err := adminUninstall(); err != nil {
		t.Fatalf("quitar: %v", err)
	}
	if st := Check(); st.Installed {
		t.Errorf("el controlador sigue instalado: %+v", st)
	}
	for _, store := range []string{"Root", "TrustedPublisher"} {
		if n, err := countCerts(store); err != nil || n != 0 {
			t.Errorf("quedaron certificados de Dopler en %s: %d (%v)", store, n, err)
		}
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
