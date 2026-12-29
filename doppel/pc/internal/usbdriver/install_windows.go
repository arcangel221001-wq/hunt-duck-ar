//go:build windows

package usbdriver

import (
	"crypto/rand"
	"crypto/x509"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"syscall"
	"time"
	"unicode/utf16"
	"unsafe"

	"doppel/internal/elevate"
)

var (
	kernel32 = syscall.NewLazyDLL("kernel32.dll")
	advapi32 = syscall.NewLazyDLL("advapi32.dll")
	wintrust = syscall.NewLazyDLL("wintrust.dll")
	crypt32  = syscall.NewLazyDLL("crypt32.dll")
	newdev   = syscall.NewLazyDLL("newdev.dll")
	setupapi = syscall.NewLazyDLL("setupapi.dll")

	procGetSystemWindowsDirectoryW = kernel32.NewProc("GetSystemWindowsDirectoryW")
	procCreateDirectoryW           = kernel32.NewProc("CreateDirectoryW")
	procLocalFree                  = kernel32.NewProc("LocalFree")
	procConvertSDDL                = advapi32.NewProc("ConvertStringSecurityDescriptorToSecurityDescriptorW")
	procCDFOpen                    = wintrust.NewProc("CryptCATCDFOpen")
	procCDFEnumCatAttributes       = wintrust.NewProc("CryptCATCDFEnumCatAttributes")
	procCDFEnumMembers             = wintrust.NewProc("CryptCATCDFEnumMembersByCDFTagEx")
	procCDFEnumMemberAttributes    = wintrust.NewProc("CryptCATCDFEnumAttributesWithCDFTag")
	procCDFClose                   = wintrust.NewProc("CryptCATCDFClose")
	procCertAddEncoded             = crypt32.NewProc("CertAddEncodedCertificateToStore")
	procCertDuplicate              = crypt32.NewProc("CertDuplicateCertificateContext")
	procCertDelete                 = crypt32.NewProc("CertDeleteCertificateFromStore")
	procCertSetProperty            = crypt32.NewProc("CertSetCertificateContextProperty")
	procDiInstallDriverW           = newdev.NewProc("DiInstallDriverW")
	procSetupUninstallOEMInfW      = setupapi.NewProc("SetupUninstallOEMInfW")
)

const (
	certStoreProvSystemW        = 10
	certSystemStoreLocalMachine = 2 << 16
	certStoreOpenExistingFlag   = 0x00004000
	certStoreReadOnlyFlag       = 0x00008000
	certEncoding                = 0x00010001 // X509_ASN_ENCODING | PKCS_7_ASN_ENCODING
	certStoreAddReplaceExisting = 3
	certFriendlyNamePropID      = 11
	errorAlreadyExists          = 183
	errorSuccessRebootRequired  = 3010
)

// Códigos de salida del proceso con permiso de administrador (los demás son
// errores de Windows tal cual).
const (
	exitNotElevated = 0x20000001
	exitWorkDir     = 0x20000002
	exitCatalog     = 0x20000003
	exitSign        = 0x20000004
	exitCertStore   = 0x20000005
	exitBadArgs     = 0x20000006
	exitCheck       = 0x20000007
)

// stepError es un paso de la instalación que falló, con su código de salida.
type stepError struct {
	code uint32
	err  error
}

func (e *stepError) Error() string { return e.err.Error() }
func (e *stepError) Unwrap() error { return e.err }

func step(code uint32, err error) error {
	if err == nil {
		return nil
	}
	var se *stepError
	if errors.As(err, &se) {
		return err
	}
	return &stepError{code: code, err: err}
}

// ExitCode convierte el resultado del instalador en un código de salida.
func ExitCode(err error) uint32 {
	var se *stepError
	var errno syscall.Errno
	switch {
	case err == nil:
		return 0
	case errors.As(err, &errno) && errno != 0:
		return uint32(errno)
	case errors.As(err, &se):
		return se.code
	default:
		return exitCheck
	}
}

// describeExit explica un código de salida del instalador.
func describeExit(code uint32) error {
	switch code {
	case 0, errorSuccessRebootRequired:
		return nil
	case exitNotElevated:
		return elevate.ErrCanceled
	case exitWorkDir:
		return errors.New("no se pudo preparar la carpeta temporal del controlador")
	case exitCatalog:
		return errors.New("Windows no pudo crear el catálogo del controlador")
	case exitSign:
		return errors.New("no se pudo firmar el controlador")
	case exitCertStore:
		return errors.New("Windows no dejó guardar el certificado del controlador")
	case exitBadArgs, exitCheck:
		return fmt.Errorf("el instalador terminó con el código 0x%08X", code)
	}
	return fmt.Errorf("Windows respondió: «%s» (código 0x%08X)", strings.TrimSpace(syscall.Errno(code).Error()), code)
}

func windowsDir() string {
	buf := make([]uint16, syscall.MAX_PATH)
	n, _, _ := procGetSystemWindowsDirectoryW.Call(uintptr(unsafe.Pointer(&buf[0])), uintptr(len(buf)))
	if n == 0 || int(n) > len(buf) {
		if d := os.Getenv("SystemRoot"); d != "" {
			return d
		}
		return `C:\Windows`
	}
	return syscall.UTF16ToString(buf[:n])
}

// Check dice si el controlador de Doppel (o el de Dopler, su nombre anterior)
// está en el almacén de controladores.
func Check() State {
	infs, _ := findOEMInfs()
	st := State{Supported: true, Installed: len(infs) > 0}
	for _, inf := range infs {
		if st.Where == "" || (st.Old && !inf.old) {
			st.Where, st.Old = inf.name, inf.old
		}
	}
	return st
}

// oemInf es una copia del INF que guarda Windows.
type oemInf struct {
	name string // oemNN.inf
	old  bool   // es el de Dopler
}

// findOEMInfs busca las copias del INF de Doppel y de Dopler que guarda
// Windows (%SystemRoot%\INF\oemNN.inf).
func findOEMInfs() ([]oemInf, error) {
	matches, err := filepath.Glob(filepath.Join(windowsDir(), "INF", "oem*.inf"))
	if err != nil {
		return nil, err
	}
	var out []oemInf
	for _, m := range matches {
		f, err := os.Open(m)
		if err != nil {
			continue
		}
		head := make([]byte, 4096)
		n, _ := io.ReadFull(f, head)
		f.Close()
		if b := head[:n&^1]; IsDoppelINF(b) {
			out = append(out, oemInf{name: filepath.Base(m), old: IsOldINF(b)})
		}
	}
	return out, nil
}

// Install instala el controlador. Si este proceso no es administrador, se
// ejecuta a sí mismo con permiso (Windows muestra el aviso).
func Install(Options) error { return run("instalar") }

// Uninstall quita el controlador y su certificado.
func Uninstall(Options) error { return run("quitar") }

func run(action string) error {
	if elevate.IsElevated() {
		return runAdmin(action)
	}
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	code, err := elevate.Run(exe, AdminFlag+" "+action, 5*time.Minute)
	if err != nil {
		return err
	}
	if err := describeExit(code); err != nil {
		return err
	}
	if st := Check(); action == "instalar" && (!st.Installed || st.Old) {
		return errors.New("el instalador terminó, pero el controlador no aparece en Windows")
	}
	return nil
}

// AdminMain es la entrada del proceso con permiso de administrador.
func AdminMain(args []string) int {
	if !elevate.IsElevated() {
		return exitNotElevated
	}
	if len(args) != 1 {
		return exitBadArgs
	}
	return int(ExitCode(runAdmin(args[0])))
}

func runAdmin(action string) error {
	switch action {
	case "instalar":
		return adminInstall()
	case "quitar":
		return adminUninstall()
	}
	return &stepError{code: exitBadArgs, err: fmt.Errorf("acción desconocida %q", action)}
}

// adminInstall arma el paquete en una carpeta que solo pueden tocar los
// administradores, crea su catálogo, lo firma con un certificado nuevo (cuya
// clave se borra enseguida), confía en ese certificado e instala el paquete.
func adminInstall() error {
	// Un paquete viejo (de otra instalación, o el de Dopler) y su certificado
	// sobran.
	if err := adminUninstall(); err != nil {
		return err
	}
	dir, err := protectedDir()
	if err != nil {
		return step(exitWorkDir, err)
	}
	defer os.RemoveAll(dir)

	inf := INF()
	infPath := filepath.Join(dir, InfName)
	catPath := filepath.Join(dir, CatName)
	cdfPath := filepath.Join(dir, "doppel_usb.cdf")
	if err := writeProtected(infPath, inf); err != nil {
		return step(exitWorkDir, err)
	}
	cdf := CDF(catPath, infPath)
	if !isASCII(cdf) {
		return step(exitCatalog, fmt.Errorf("la carpeta de Windows tiene caracteres que el catálogo no admite: %s", dir))
	}
	if err := writeProtected(cdfPath, []byte(cdf)); err != nil {
		return step(exitWorkDir, err)
	}
	if err := makeCatalog(cdfPath); err != nil {
		return step(exitCatalog, err)
	}
	cat, err := os.ReadFile(catPath)
	if err != nil {
		return step(exitCatalog, err)
	}
	// El catálogo debe dar por bueno solo el INF de Doppel (y no otra cosa
	// que se pudiera colar antes de firmar).
	if err := checkCatalogOnly(cat, inf); err != nil {
		return step(exitCatalog, err)
	}

	signer, err := NewSigner(time.Now())
	if err != nil {
		return step(exitSign, err)
	}
	signed, err := signer.SignCatalog(cat)
	signer.Forget()
	if err != nil {
		return step(exitSign, err)
	}
	if err := os.Remove(catPath); err != nil {
		return step(exitWorkDir, err)
	}
	if err := writeProtected(catPath, signed); err != nil {
		return step(exitWorkDir, err)
	}

	for _, store := range []string{"Root", "TrustedPublisher"} {
		if err := addCert(store, signer.Cert.Raw); err != nil {
			removeCerts()
			return step(exitCertStore, fmt.Errorf("almacén %s: %w", store, err))
		}
	}
	if err := installDriver(infPath); err != nil {
		removeCerts()
		return err
	}
	return nil
}

// adminUninstall quita del almacén los paquetes de Doppel (y los de Dopler) y
// sus certificados.
func adminUninstall() error {
	infs, err := findOEMInfs()
	if err != nil {
		return err
	}
	for _, inf := range infs {
		if err := deleteDriver(inf.name); err != nil {
			return err
		}
	}
	if err := removeCerts(); err != nil {
		return step(exitCertStore, err)
	}
	return nil
}

func isASCII(s string) bool {
	for i := 0; i < len(s); i++ {
		if s[i] >= 0x80 {
			return false
		}
	}
	return true
}

// adminOnlySDDL: dueño y permisos solo para Administradores y SYSTEM, sin
// heredar nada de la carpeta de arriba.
const adminOnlySDDL = "O:BAD:P(A;OICI;FA;;;SY)(A;OICI;FA;;;BA)"

// securityAttributes prepara SECURITY_ATTRIBUTES con adminOnlySDDL; free
// libera la memoria de Windows.
func securityAttributes() (sa *syscall.SecurityAttributes, free func(), err error) {
	sddl, _ := syscall.UTF16PtrFromString(adminOnlySDDL)
	var sd uintptr
	r, _, e := procConvertSDDL.Call(uintptr(unsafe.Pointer(sddl)), 1, uintptr(unsafe.Pointer(&sd)), 0)
	if r == 0 {
		return nil, nil, fmt.Errorf("permisos de la carpeta: %w", e)
	}
	sa = &syscall.SecurityAttributes{SecurityDescriptor: sd}
	sa.Length = uint32(unsafe.Sizeof(*sa))
	return sa, func() { procLocalFree.Call(sd) }, nil
}

// protectedDir crea una carpeta nueva en %SystemRoot%\Temp que solo pueden
// leer y escribir los administradores: así nadie puede cambiar el INF entre
// que se escribe y se firma.
func protectedDir() (string, error) {
	sa, free, err := securityAttributes()
	if err != nil {
		return "", err
	}
	defer free()
	base := filepath.Join(windowsDir(), "Temp")
	for i := 0; i < 8; i++ {
		var b [8]byte
		if _, err := rand.Read(b[:]); err != nil {
			return "", err
		}
		dir := filepath.Join(base, "doppel-usb-"+hex.EncodeToString(b[:]))
		p, err := syscall.UTF16PtrFromString(dir)
		if err != nil {
			return "", err
		}
		r, _, e := procCreateDirectoryW.Call(uintptr(unsafe.Pointer(p)), uintptr(unsafe.Pointer(sa)))
		if r != 0 {
			return dir, nil
		}
		if errno, ok := e.(syscall.Errno); !ok || errno != errorAlreadyExists {
			return "", fmt.Errorf("carpeta %s: %w", dir, e)
		}
	}
	return "", errors.New("no se pudo crear una carpeta temporal nueva")
}

// writeProtected crea un archivo nuevo (falla si ya existe) con los mismos
// permisos que la carpeta protegida.
func writeProtected(path string, data []byte) error {
	sa, free, err := securityAttributes()
	if err != nil {
		return err
	}
	defer free()
	p, err := syscall.UTF16PtrFromString(path)
	if err != nil {
		return err
	}
	h, err := syscall.CreateFile(p, syscall.GENERIC_WRITE, 0, sa, syscall.CREATE_NEW, syscall.FILE_ATTRIBUTE_NORMAL, 0)
	if err != nil {
		return fmt.Errorf("%s: %w", filepath.Base(path), err)
	}
	f := os.NewFile(uintptr(h), path)
	_, werr := f.Write(data)
	cerr := f.Close()
	if werr != nil {
		return werr
	}
	return cerr
}

var (
	cdfOnce     sync.Once
	cdfCallback uintptr
	cdfMu       sync.Mutex
	cdfErrors   []string
)

// utf16PtrToString lee una cadena de Windows terminada en cero.
func utf16PtrToString(p *uint16) string {
	if p == nil {
		return ""
	}
	var s []uint16
	for ptr := unsafe.Pointer(p); len(s) < 4096; ptr = unsafe.Add(ptr, 2) {
		c := *(*uint16)(ptr)
		if c == 0 {
			break
		}
		s = append(s, c)
	}
	return string(utf16.Decode(s))
}

// cdfError recibe los errores con los que Windows rechaza la definición del catálogo.
func cdfError(area, code uintptr, line *uint16) uintptr {
	text := utf16PtrToString(line)
	cdfMu.Lock()
	cdfErrors = append(cdfErrors, fmt.Sprintf("área 0x%X, error 0x%X: %s", area, code, strings.TrimSpace(text)))
	cdfMu.Unlock()
	return 0
}

// makeCatalog crea el catálogo con la API de Windows (lo mismo que MakeCat).
func makeCatalog(cdfPath string) error {
	if err := procCDFOpen.Find(); err != nil {
		return fmt.Errorf("esta versión de Windows no puede crear catálogos: %w", err)
	}
	cdfOnce.Do(func() { cdfCallback = syscall.NewCallback(cdfError) })
	cdfMu.Lock()
	cdfErrors = nil
	cdfMu.Unlock()

	p, err := syscall.UTF16PtrFromString(cdfPath)
	if err != nil {
		return err
	}
	h, _, e := procCDFOpen.Call(uintptr(unsafe.Pointer(p)), cdfCallback)
	if h == 0 {
		return fmt.Errorf("CryptCATCDFOpen: %v %s", e, strings.Join(cdfErrorsCopy(), "; "))
	}
	for attr := uintptr(0); ; {
		attr, _, _ = procCDFEnumCatAttributes.Call(h, attr, cdfCallback)
		if attr == 0 {
			break
		}
	}
	var member uintptr
	for tag := uintptr(0); ; {
		tag, _, _ = procCDFEnumMembers.Call(h, tag, cdfCallback, uintptr(unsafe.Pointer(&member)), 1, 0)
		if tag == 0 {
			break
		}
		for attr := uintptr(0); ; {
			attr, _, _ = procCDFEnumMemberAttributes.Call(h, tag, member, attr, cdfCallback)
			if attr == 0 {
				break
			}
		}
	}
	if r, _, e := procCDFClose.Call(h); r == 0 {
		return fmt.Errorf("CryptCATCDFClose: %v %s", e, strings.Join(cdfErrorsCopy(), "; "))
	}
	if errs := cdfErrorsCopy(); len(errs) > 0 {
		return fmt.Errorf("la definición del catálogo tiene errores: %s", strings.Join(errs, "; "))
	}
	return nil
}

func cdfErrorsCopy() []string {
	cdfMu.Lock()
	defer cdfMu.Unlock()
	return append([]string(nil), cdfErrors...)
}

func openMachineStore(name string, readOnly bool) (syscall.Handle, error) {
	n, err := syscall.UTF16PtrFromString(name)
	if err != nil {
		return 0, err
	}
	flags := uint32(certSystemStoreLocalMachine)
	if readOnly {
		flags |= certStoreOpenExistingFlag | certStoreReadOnlyFlag
	}
	return syscall.CertOpenStore(certStoreProvSystemW, 0, 0, flags, uintptr(unsafe.Pointer(n)))
}

type cryptDataBlob struct {
	Size uint32
	Data *byte
}

// addCert agrega el certificado (solo la parte pública) al almacén de la PC.
func addCert(store string, der []byte) error {
	h, err := openMachineStore(store, false)
	if err != nil {
		return err
	}
	defer syscall.CertCloseStore(h, 0)
	var ctx *syscall.CertContext
	r, _, e := procCertAddEncoded.Call(uintptr(h), certEncoding, uintptr(unsafe.Pointer(&der[0])), uintptr(len(der)),
		certStoreAddReplaceExisting, uintptr(unsafe.Pointer(&ctx)))
	if r == 0 {
		return e
	}
	defer syscall.CertFreeCertificateContext(ctx)
	name, _ := syscall.UTF16FromString("Doppel (controlador USB de esta PC)")
	blob := cryptDataBlob{Size: uint32(2 * len(name)), Data: (*byte)(unsafe.Pointer(&name[0]))}
	procCertSetProperty.Call(uintptr(unsafe.Pointer(ctx)), certFriendlyNamePropID, 0, uintptr(unsafe.Pointer(&blob)))
	return nil
}

// isDoppelCert dice si un certificado del almacén es uno de los que agrega
// Doppel (o los que agregaba Dopler, su nombre anterior).
func isDoppelCert(ctx *syscall.CertContext) bool {
	der := unsafe.Slice(ctx.EncodedCert, ctx.Length)
	c, err := x509.ParseCertificate(der)
	if err != nil {
		return false
	}
	for _, name := range []string{CertName, OldCertName} {
		if c.Subject.CommonName == name && c.Issuer.CommonName == name {
			return true
		}
	}
	return false
}

// countCerts cuenta los certificados de Doppel en un almacén de la PC.
func countCerts(store string) (int, error) {
	h, err := openMachineStore(store, true)
	if err != nil {
		return 0, err
	}
	defer syscall.CertCloseStore(h, 0)
	n := 0
	var ctx *syscall.CertContext
	for {
		ctx, err = syscall.CertEnumCertificatesInStore(h, ctx)
		if ctx == nil {
			return n, nil
		}
		if isDoppelCert(ctx) {
			n++
		}
	}
}

// removeCerts borra los certificados de Doppel de los almacenes de la PC.
func removeCerts() error {
	var firstErr error
	for _, store := range []string{"TrustedPublisher", "Root"} {
		h, err := openMachineStore(store, false)
		if err != nil {
			if firstErr == nil {
				firstErr = err
			}
			continue
		}
		var ctx *syscall.CertContext
		for {
			ctx, _ = syscall.CertEnumCertificatesInStore(h, ctx)
			if ctx == nil {
				break
			}
			if !isDoppelCert(ctx) {
				continue
			}
			dup, _, _ := procCertDuplicate.Call(uintptr(unsafe.Pointer(ctx)))
			if r, _, e := procCertDelete.Call(dup); r == 0 && firstErr == nil {
				firstErr = fmt.Errorf("almacén %s: %w", store, e)
			}
		}
		syscall.CertCloseStore(h, 0)
	}
	return firstErr
}

// installDriver agrega el paquete al almacén de controladores de Windows y
// lo instala en las tabletas conectadas que no tengan uno mejor.
func installDriver(infPath string) error {
	p, err := syscall.UTF16PtrFromString(infPath)
	if err != nil {
		return err
	}
	var reboot int32
	r, _, e := procDiInstallDriverW.Call(0, uintptr(unsafe.Pointer(p)), 0, uintptr(unsafe.Pointer(&reboot)))
	if r != 0 {
		return nil
	}
	errno, _ := e.(syscall.Errno)
	// El paquete quedó en el almacén, pero la tableta conectada ya tiene un
	// controlador mejor (el del fabricante) o no hay ninguna conectada: está bien.
	const errorNoMoreItems, errorNoSuchDevinst = 259, 0xE000020B
	if errno == errorNoMoreItems || errno == errorNoSuchDevinst {
		if infs, _ := findOEMInfs(); len(infs) > 0 {
			return nil
		}
	}
	if errno != 0 {
		return errno
	}
	return errors.New("DiInstallDriver falló sin decir por qué")
}

// deleteDriver quita un paquete (oemNN.inf) de los dispositivos y del almacén.
func deleteDriver(oemInf string) error {
	pnputil := filepath.Join(windowsDir(), "System32", "pnputil.exe")
	cmd := exec.Command(pnputil, "/delete-driver", oemInf, "/uninstall", "/force")
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000} // CREATE_NO_WINDOW
	out, err := cmd.CombinedOutput()
	if err == nil {
		return nil
	}
	var ee *exec.ExitError
	if errors.As(err, &ee) && ee.ExitCode() == errorSuccessRebootRequired {
		return nil
	}
	// Windows viejo sin «/delete-driver»: se borra solo del almacén.
	name, _ := syscall.UTF16PtrFromString(oemInf)
	const suoiForceDelete = 1
	if r, _, e := procSetupUninstallOEMInfW.Call(uintptr(unsafe.Pointer(name)), suoiForceDelete, 0); r == 0 {
		return fmt.Errorf("no se pudo quitar %s: %v (%v: %s)", oemInf, e, err, strings.TrimSpace(string(out)))
	}
	return nil
}
