package usbdriver

import (
	"bytes"
	"crypto"
	"crypto/rsa"
	"crypto/sha1"
	"crypto/sha256"
	"crypto/x509"
	"encoding/asn1"
	"encoding/pem"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// fakeCatalog arma un catálogo sin firmar como el que deja MakeCat: un PKCS #7
// sin firmantes con una lista de confianza (CTL) de un miembro.
func fakeCatalog(t *testing.T) []byte {
	t.Helper()
	oid := func(o asn1.ObjectIdentifier) []byte { return mustOID(o) }
	utc, err := asn1.Marshal(time.Date(2026, 12, 28, 0, 0, 0, 0, time.UTC))
	if err != nil {
		t.Fatal(err)
	}
	member := tlv(0x30,
		tlv(0x04, utf16LE("ABCDEF")[2:]),
		tlv(0x31, attribute(asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 12, 2, 1}, tlv(0x30, tlv(0x1E, []byte{0, 'F', 0, 'i', 0, 'l', 0, 'e'})))),
	)
	ctl := tlv(0x30,
		tlv(0x30, oid(asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 12, 1, 1})),
		tlv(0x04, bytes.Repeat([]byte{0x42}, 16)),
		utc,
		tlv(0x30, oid(asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 12, 1, 2}), []byte{0x05, 0x00}),
		tlv(0x30, member),
	)
	sd := tlv(0x30,
		[]byte{0x02, 0x01, 0x01},
		tlv(0x31),
		tlv(0x30, oid(oidCTL), tlv(0xA0, ctl)),
		tlv(0x31),
	)
	return tlv(0x30, oid(oidSignedData), tlv(0xA0, sd))
}

func newTestSigner(t *testing.T) *Signer {
	t.Helper()
	s, err := NewSigner(time.Now())
	if err != nil {
		t.Fatal(err)
	}
	return s
}

func TestSignerCertificate(t *testing.T) {
	s := newTestSigner(t)
	c := s.Cert
	if c.Subject.CommonName != CertName || c.Issuer.CommonName != CertName {
		t.Fatalf("nombre: %v / %v", c.Subject, c.Issuer)
	}
	if c.IsCA || !c.BasicConstraintsValid {
		t.Fatal("el certificado no debe poder emitir otros certificados")
	}
	if len(c.ExtKeyUsage) != 1 || c.ExtKeyUsage[0] != x509.ExtKeyUsageCodeSigning {
		t.Fatalf("uso extendido: %v", c.ExtKeyUsage)
	}
	if c.KeyUsage != x509.KeyUsageDigitalSignature {
		t.Fatalf("uso: %v", c.KeyUsage)
	}
	// Go no acepta como emisor a un certificado que no es de autoridad (justo
	// lo que se busca); se comprueba la autofirma directamente.
	if err := c.CheckSignature(c.SignatureAlgorithm, c.RawTBSCertificate, c.Signature); err != nil {
		t.Fatalf("no es autofirmado: %v", err)
	}
	if !bytes.Equal(c.RawIssuer, c.RawSubject) {
		t.Fatal("emisor y sujeto deben ser el mismo")
	}
	if c.NotAfter.Year() != 2049 || time.Until(c.NotBefore) > 0 {
		t.Fatalf("vigencia: %v – %v", c.NotBefore, c.NotAfter)
	}
	if k := c.PublicKey.(*rsa.PublicKey); k.N.BitLen() != 3072 {
		t.Fatalf("clave de %d bits", k.N.BitLen())
	}
	if c.SerialNumber.Sign() <= 0 {
		t.Fatal("el número de serie debe ser positivo")
	}
}

func TestForgetDropsTheKey(t *testing.T) {
	s := newTestSigner(t)
	d := s.key.D
	s.Forget()
	if s.key != nil || d.Sign() != 0 {
		t.Fatal("la clave sigue en memoria")
	}
	if _, err := s.SignCatalog(fakeCatalog(t)); err == nil {
		t.Fatal("se pudo firmar sin clave")
	}
	s.Forget() // dos veces no falla
}

type signerInfo struct {
	Version   int
	Issuer    asn1.RawValue
	DigestAlg asn1.RawValue
	Attrs     asn1.RawValue `asn1:"tag:0"`
	SigAlg    asn1.RawValue
	Signature []byte
}

type issuerSerial struct {
	Issuer asn1.RawValue
	Serial asn1.RawValue
}

func TestSignCatalogStructure(t *testing.T) {
	cat := fakeCatalog(t)
	s := newTestSigner(t)
	signed, err := s.SignCatalog(cat)
	if err != nil {
		t.Fatal(err)
	}
	// El contenido firmado queda igual.
	innerA, digA, err := catalogContent(cat)
	if err != nil {
		t.Fatal(err)
	}
	innerB, digB, err := catalogContent(signed)
	if err != nil {
		t.Fatal(err)
	}
	if !bytes.Equal(innerA, innerB) || !bytes.Equal(digA, digB) {
		t.Fatal("la firma cambió el contenido del catálogo")
	}

	var ci contentInfo
	if _, err := asn1.Unmarshal(signed, &ci); err != nil {
		t.Fatal(err)
	}
	var sd signedData
	if _, err := asn1.Unmarshal(ci.Content.Bytes, &sd); err != nil {
		t.Fatal(err)
	}
	if sd.Version != 1 {
		t.Fatalf("versión %d", sd.Version)
	}
	if !bytes.Equal(sd.Certificates.Bytes, s.Cert.Raw) {
		t.Fatal("falta el certificado")
	}
	var si signerInfo
	if rest, err := asn1.Unmarshal(sd.SignerInfos.Bytes, &si); err != nil || len(rest) != 0 {
		t.Fatalf("firmante: %v (%d bytes de más)", err, len(rest))
	}
	var is issuerSerial
	if _, err := asn1.Unmarshal(si.Issuer.FullBytes, &is); err != nil {
		t.Fatal(err)
	}
	if !bytes.Equal(is.Issuer.FullBytes, s.Cert.RawIssuer) {
		t.Fatal("el emisor no coincide")
	}
	// La firma es sobre los atributos codificados como SET.
	set := append([]byte{0x31}, si.Attrs.FullBytes[1:]...)
	h := sha256.Sum256(set)
	if err := rsa.VerifyPKCS1v15(s.Cert.PublicKey.(*rsa.PublicKey), crypto.SHA256, h[:], si.Signature); err != nil {
		t.Fatalf("firma inválida: %v", err)
	}
	// El resumen firmado es el del contenido de la lista.
	sum := sha256.Sum256(digA)
	if !bytes.Contains(si.Attrs.Bytes, sum[:]) {
		t.Fatal("el resumen del contenido no está en los atributos")
	}
	for _, o := range []asn1.ObjectIdentifier{oidContentType, oidMessageDigest, oidSpcSpOpusInfo, oidSpcStatementType} {
		if !bytes.Contains(si.Attrs.Bytes, mustOID(o)) {
			t.Fatalf("falta el atributo %v", o)
		}
	}
}

// OpenSSL es otra implementación de PKCS #7: si acepta la firma, el formato
// y las cuentas están bien (Windows verifica lo mismo, más su cadena).
func TestSignCatalogOpenSSL(t *testing.T) {
	openssl, err := exec.LookPath("openssl")
	if err != nil {
		t.Skip("no hay openssl")
	}
	dir := t.TempDir()
	cat := fakeCatalog(t)
	s := newTestSigner(t)
	signed, err := s.SignCatalog(cat)
	if err != nil {
		t.Fatal(err)
	}
	_, digested, _ := catalogContent(cat)
	write := func(name string, b []byte) string {
		p := filepath.Join(dir, name)
		if err := os.WriteFile(p, b, 0o600); err != nil {
			t.Fatal(err)
		}
		return p
	}
	catPath := write("doppel_usb.cat", signed)
	content := write("lista.bin", digested)
	certPath := write("cert.pem", pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: s.Cert.Raw}))

	out, err := exec.Command(openssl, "smime", "-verify", "-inform", "DER", "-in", catPath,
		"-content", content, "-CAfile", certPath, "-purpose", "any", "-binary", "-out", os.DevNull).CombinedOutput()
	if err != nil {
		t.Fatalf("OpenSSL rechazó la firma: %v\n%s", err, out)
	}
	if !strings.Contains(string(out), "Verification successful") {
		t.Fatalf("OpenSSL: %s", out)
	}

	// Con otro contenido, la firma ya no vale.
	bad := write("otra.bin", append([]byte{0}, digested...))
	if out, err := exec.Command(openssl, "smime", "-verify", "-inform", "DER", "-in", catPath,
		"-content", bad, "-CAfile", certPath, "-purpose", "any", "-binary", "-out", os.DevNull).CombinedOutput(); err == nil {
		t.Fatalf("OpenSSL aceptó un contenido cambiado: %s", out)
	}

	// El certificado de adentro es el nuestro.
	out, err = exec.Command(openssl, "pkcs7", "-inform", "DER", "-in", catPath, "-print_certs", "-noout").CombinedOutput()
	if err != nil || !strings.Contains(string(out), "controlador USB") {
		t.Fatalf("certificados: %v\n%s", err, out)
	}
}

func TestCatalogContentRejectsOtherFiles(t *testing.T) {
	for name, b := range map[string][]byte{
		"vacío":   nil,
		"basura":  []byte("hola"),
		"un INF":  INF(),
		"sin CTL": tlv(0x30, mustOID(oidSignedData), tlv(0xA0, tlv(0x30, []byte{2, 1, 1}, tlv(0x31), tlv(0x30, mustOID(oidSHA256)), tlv(0x31)))),
	} {
		if _, _, err := catalogContent(b); err == nil {
			t.Errorf("%s: se aceptó como catálogo", name)
		}
	}
}

func TestTLVLongLengths(t *testing.T) {
	for _, n := range []int{0, 1, 127, 128, 255, 256, 65535, 65536} {
		b := tlv(0x04, make([]byte, n))
		var v asn1.RawValue
		rest, err := asn1.Unmarshal(b, &v)
		if err != nil || len(rest) != 0 || len(v.Bytes) != n {
			t.Fatalf("longitud %d: %v", n, err)
		}
	}
}

// fakeCatalogWith arma un catálogo sin firmar con un miembro por resumen,
// como los de Windows: cada miembro lleva su DigestInfo dentro del atributo
// SPC_INDIRECT_DATA.
func fakeCatalogWith(t *testing.T, digests ...[]byte) []byte {
	t.Helper()
	var members [][]byte
	for _, d := range digests {
		alg := oidSHA256
		if len(d) == 20 {
			alg = oidSHA1
		}
		indirect := tlv(0x30,
			tlv(0x30, mustOID(asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 2, 1, 25}), tlv(0xA2, tlv(0x80, []byte("x")))),
			tlv(0x30, tlv(0x30, mustOID(alg), []byte{0x05, 0x00}), tlv(0x04, d)),
		)
		members = append(members, tlv(0x30,
			tlv(0x04, []byte("tag")),
			tlv(0x31, attribute(asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 2, 1, 4}, indirect)),
		))
	}
	utc, _ := asn1.Marshal(time.Date(2026, 12, 28, 0, 0, 0, 0, time.UTC))
	ctl := tlv(0x30,
		tlv(0x30, mustOID(asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 12, 1, 1})),
		tlv(0x04, bytes.Repeat([]byte{1}, 16)),
		utc,
		tlv(0x30, mustOID(asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 12, 1, 2}), []byte{0x05, 0x00}),
		tlv(0x30, members...),
	)
	sd := tlv(0x30, []byte{0x02, 0x01, 0x01}, tlv(0x31), tlv(0x30, mustOID(oidCTL), tlv(0xA0, ctl)), tlv(0x31))
	return tlv(0x30, mustOID(oidSignedData), tlv(0xA0, sd))
}

func TestCheckCatalogOnly(t *testing.T) {
	inf := INF()
	s256 := sha256.Sum256(inf)
	s1 := sha1.Sum(inf)
	other := sha256.Sum256([]byte("otro archivo"))

	if err := checkCatalogOnly(fakeCatalogWith(t, s256[:]), inf); err != nil {
		t.Fatalf("solo el INF: %v", err)
	}
	if err := checkCatalogOnly(fakeCatalogWith(t, s1[:], s256[:]), inf); err != nil {
		t.Fatalf("INF con SHA-1 y SHA-256: %v", err)
	}
	if err := checkCatalogOnly(fakeCatalogWith(t, s256[:], other[:]), inf); err == nil {
		t.Fatal("se aceptó un catálogo con otro archivo")
	}
	if err := checkCatalogOnly(fakeCatalogWith(t, s1[:]), inf); err == nil {
		t.Fatal("se aceptó un catálogo sin el SHA-256 del INF")
	}
	if err := checkCatalogOnly(fakeCatalogWith(t), inf); err == nil {
		t.Fatal("se aceptó un catálogo vacío")
	}
	// Firmado sigue igual.
	s := newTestSigner(t)
	signed, err := s.SignCatalog(fakeCatalogWith(t, s256[:]))
	if err != nil {
		t.Fatal(err)
	}
	if err := checkCatalogOnly(signed, inf); err != nil {
		t.Fatalf("firmado: %v", err)
	}
}
