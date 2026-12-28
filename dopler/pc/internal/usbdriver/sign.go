package usbdriver

import (
	"bytes"
	"crypto"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha1"
	"crypto/sha256"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/asn1"
	"errors"
	"fmt"
	"math/big"
	"sort"
	"time"
)

var (
	oidSignedData       = asn1.ObjectIdentifier{1, 2, 840, 113549, 1, 7, 2}
	oidCTL              = asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 10, 1}
	oidSHA256           = asn1.ObjectIdentifier{2, 16, 840, 1, 101, 3, 4, 2, 1}
	oidRSAEncryption    = asn1.ObjectIdentifier{1, 2, 840, 113549, 1, 1, 1}
	oidContentType      = asn1.ObjectIdentifier{1, 2, 840, 113549, 1, 9, 3}
	oidMessageDigest    = asn1.ObjectIdentifier{1, 2, 840, 113549, 1, 9, 4}
	oidSpcSpOpusInfo    = asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 2, 1, 12}
	oidSpcStatementType = asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 2, 1, 11}
	oidSpcIndividual    = asn1.ObjectIdentifier{1, 3, 6, 1, 4, 1, 311, 2, 1, 21}
)

// Signer es un certificado de un solo uso para firmar el catálogo. La clave
// solo existe en la memoria de este proceso: Forget la borra.
type Signer struct {
	Cert *x509.Certificate
	key  *rsa.PrivateKey
}

// certNotAfter: los certificados raíz que agrega Dopler valen hasta aquí (la
// firma del catálogo no lleva sello de tiempo, así que vale mientras valga el
// certificado). Hasta 2049 la fecha se guarda como UTCTime, que lee cualquier
// versión de Windows.
var certNotAfter = time.Date(2049, 12, 31, 23, 59, 59, 0, time.UTC)

// NewSigner crea una clave RSA nueva y su certificado autofirmado, válido
// solo para firmar código y sin poder emitir otros certificados.
func NewSigner(now time.Time) (*Signer, error) {
	key, err := rsa.GenerateKey(rand.Reader, 3072)
	if err != nil {
		return nil, err
	}
	serial, err := rand.Int(rand.Reader, new(big.Int).Lsh(big.NewInt(1), 127))
	if err != nil {
		return nil, err
	}
	tmpl := &x509.Certificate{
		SerialNumber:          serial.Add(serial, big.NewInt(1)),
		Subject:               pkix.Name{CommonName: CertName, Organization: []string{"Dopler"}},
		NotBefore:             now.Add(-48 * time.Hour).UTC(),
		NotAfter:              certNotAfter,
		KeyUsage:              x509.KeyUsageDigitalSignature,
		ExtKeyUsage:           []x509.ExtKeyUsage{x509.ExtKeyUsageCodeSigning},
		BasicConstraintsValid: true,
		IsCA:                  false,
	}
	der, err := x509.CreateCertificate(rand.Reader, tmpl, tmpl, &key.PublicKey, key)
	if err != nil {
		return nil, err
	}
	cert, err := x509.ParseCertificate(der)
	if err != nil {
		return nil, err
	}
	return &Signer{Cert: cert, key: key}, nil
}

// Forget borra la clave privada: después de firmar ya no se puede firmar
// nada más con este certificado.
func (s *Signer) Forget() {
	if s.key == nil {
		return
	}
	wipe := func(n *big.Int) {
		if n == nil {
			return
		}
		w := n.Bits()
		for i := range w {
			w[i] = 0
		}
		n.SetInt64(0)
	}
	wipe(s.key.D)
	for _, p := range s.key.Primes {
		wipe(p)
	}
	wipe(s.key.Precomputed.Dp)
	wipe(s.key.Precomputed.Dq)
	wipe(s.key.Precomputed.Qinv)
	s.key = nil
}

type contentInfo struct {
	ContentType asn1.ObjectIdentifier
	Content     asn1.RawValue `asn1:"explicit,optional,tag:0"`
}

type signedData struct {
	Version          int
	DigestAlgorithms asn1.RawValue
	ContentInfo      asn1.RawValue
	Certificates     asn1.RawValue `asn1:"optional,tag:0"`
	CRLs             asn1.RawValue `asn1:"optional,tag:1"`
	SignerInfos      asn1.RawValue
}

// catalogContent separa un catálogo de Windows (PKCS #7 con una lista de
// confianza adentro) y devuelve su ContentInfo interno tal cual y los bytes
// que se firman: el contenido de la lista sin su etiqueta ni su longitud,
// como en PKCS #7 v1.5 y Authenticode.
func catalogContent(cat []byte) (inner, digested []byte, err error) {
	var ci contentInfo
	rest, err := asn1.Unmarshal(cat, &ci)
	if err != nil {
		return nil, nil, fmt.Errorf("catálogo ilegible: %w", err)
	}
	if len(rest) != 0 || !ci.ContentType.Equal(oidSignedData) {
		return nil, nil, errors.New("el catálogo no es un PKCS #7 firmado")
	}
	var sd signedData
	if rest, err = asn1.Unmarshal(ci.Content.Bytes, &sd); err != nil || len(rest) != 0 {
		return nil, nil, fmt.Errorf("catálogo ilegible (SignedData): %v", err)
	}
	var eci contentInfo
	if rest, err = asn1.Unmarshal(sd.ContentInfo.FullBytes, &eci); err != nil || len(rest) != 0 {
		return nil, nil, fmt.Errorf("catálogo ilegible (contenido): %v", err)
	}
	if !eci.ContentType.Equal(oidCTL) {
		return nil, nil, fmt.Errorf("el catálogo no trae una lista de confianza (%v)", eci.ContentType)
	}
	var ctl asn1.RawValue
	if rest, err = asn1.Unmarshal(eci.Content.Bytes, &ctl); err != nil || len(rest) != 0 || ctl.Tag != asn1.TagSequence {
		return nil, nil, fmt.Errorf("catálogo ilegible (lista): %v", err)
	}
	return sd.ContentInfo.FullBytes, ctl.Bytes, nil
}

// SignCatalog firma un catálogo hecho por Windows (CryptCATCDF*, como MakeCat)
// con SHA-256, del mismo modo que signtool: PKCS #7 con el certificado y
// los atributos de Authenticode.
func (s *Signer) SignCatalog(cat []byte) ([]byte, error) {
	if s.key == nil {
		return nil, errors.New("la clave ya se borró")
	}
	inner, digested, err := catalogContent(cat)
	if err != nil {
		return nil, err
	}
	digest := sha256.Sum256(digested)
	attrs := [][]byte{
		attribute(oidContentType, mustOID(oidCTL)),
		attribute(oidSpcSpOpusInfo, tlv(0x30)),
		attribute(oidSpcStatementType, tlv(0x30, mustOID(oidSpcIndividual))),
		attribute(oidMessageDigest, tlv(0x04, digest[:])),
	}
	// DER: los elementos de un SET OF van ordenados.
	sort.Slice(attrs, func(i, j int) bool { return bytes.Compare(attrs[i], attrs[j]) < 0 })
	signedAttrs := tlv(0x31, attrs...) // se firma como SET...
	h := sha256.Sum256(signedAttrs)
	sig, err := rsa.SignPKCS1v15(rand.Reader, s.key, crypto.SHA256, h[:])
	if err != nil {
		return nil, err
	}
	serial, err := asn1.Marshal(s.Cert.SerialNumber)
	if err != nil {
		return nil, err
	}
	sha256Alg := tlv(0x30, mustOID(oidSHA256), []byte{0x05, 0x00})
	signerInfo := tlv(0x30,
		[]byte{0x02, 0x01, 0x01}, // versión 1
		tlv(0x30, s.Cert.RawIssuer, serial),
		sha256Alg,
		tlv(0xA0, attrs...), // ...y se guarda como [0] IMPLICIT
		tlv(0x30, mustOID(oidRSAEncryption), []byte{0x05, 0x00}),
		tlv(0x04, sig),
	)
	sd := tlv(0x30,
		[]byte{0x02, 0x01, 0x01},
		tlv(0x31, sha256Alg),
		inner,
		tlv(0xA0, s.Cert.Raw),
		tlv(0x31, signerInfo),
	)
	return tlv(0x30, mustOID(oidSignedData), tlv(0xA0, sd)), nil
}

func attribute(oid asn1.ObjectIdentifier, value []byte) []byte {
	return tlv(0x30, mustOID(oid), tlv(0x31, value))
}

func mustOID(oid asn1.ObjectIdentifier) []byte {
	b, err := asn1.Marshal(oid)
	if err != nil {
		panic(err)
	}
	return b
}

// tlv codifica un elemento DER con su etiqueta y longitud.
func tlv(tag byte, parts ...[]byte) []byte {
	n := 0
	for _, p := range parts {
		n += len(p)
	}
	out := make([]byte, 0, n+6)
	out = append(out, tag)
	switch {
	case n < 0x80:
		out = append(out, byte(n))
	default:
		var l []byte
		for v := n; v > 0; v >>= 8 {
			l = append([]byte{byte(v)}, l...)
		}
		out = append(out, 0x80|byte(len(l)))
		out = append(out, l...)
	}
	for _, p := range parts {
		out = append(out, p...)
	}
	return out
}

var oidSHA1 = asn1.ObjectIdentifier{1, 3, 14, 3, 2, 26}

// catalogDigests devuelve todos los resúmenes de archivos que hay en la lista
// del catálogo (cada DigestInfo: SEQUENCE { algoritmo SHA-1 o SHA-256, OCTET
// STRING }), estén donde estén. Así se comprueba que el catálogo que se va a
// firmar no da por buenos otros archivos además del INF de Dopler.
func catalogDigests(cat []byte) ([][]byte, error) {
	_, digested, err := catalogContent(cat)
	if err != nil {
		return nil, err
	}
	var out [][]byte
	var walk func(b []byte, depth int) error
	walk = func(b []byte, depth int) error {
		if depth > 32 {
			return errors.New("lista del catálogo demasiado anidada")
		}
		for len(b) > 0 {
			var el asn1.RawValue
			var err error
			if b, err = asn1.Unmarshal(b, &el); err != nil {
				return fmt.Errorf("lista del catálogo ilegible: %w", err)
			}
			if !el.IsCompound {
				// Un OCTET STRING puede llevar una estructura adentro: se
				// revisa si se lee entera (si no, son datos y no importa).
				if el.Class == asn1.ClassUniversal && el.Tag == asn1.TagOctetString && len(el.Bytes) > 0 && el.Bytes[0] == 0x30 {
					saved := len(out)
					if walk(el.Bytes, depth+1) != nil {
						out = out[:saved]
					}
				}
				continue
			}
			if d, ok := digestInfo(el); ok {
				out = append(out, d)
				continue
			}
			// Los valores de los atributos van dentro de SET, SEQUENCE o
			// etiquetas de contexto.
			if err := walk(el.Bytes, depth+1); err != nil {
				return err
			}
		}
		return nil
	}
	if err := walk(digested, 0); err != nil {
		return nil, err
	}
	return out, nil
}

// digestInfo reconoce un DigestInfo de SHA-1 o SHA-256.
func digestInfo(el asn1.RawValue) ([]byte, bool) {
	if el.Class != asn1.ClassUniversal || el.Tag != asn1.TagSequence {
		return nil, false
	}
	var di struct {
		Alg struct {
			Algorithm  asn1.ObjectIdentifier
			Parameters asn1.RawValue `asn1:"optional"`
		}
		Digest []byte
	}
	if rest, err := asn1.Unmarshal(el.FullBytes, &di); err != nil || len(rest) != 0 {
		return nil, false
	}
	switch {
	case di.Alg.Algorithm.Equal(oidSHA256) && len(di.Digest) == 32,
		di.Alg.Algorithm.Equal(oidSHA1) && len(di.Digest) == 20:
		return di.Digest, true
	}
	return nil, false
}

// checkCatalogOnly comprueba que el catálogo solo da por bueno el archivo
// data (con su resumen SHA-256, y si está, también con el SHA-1).
func checkCatalogOnly(cat, data []byte) error {
	digests, err := catalogDigests(cat)
	if err != nil {
		return err
	}
	s256 := sha256.Sum256(data)
	s1 := sha1.Sum(data)
	found := false
	for _, d := range digests {
		switch {
		case bytes.Equal(d, s256[:]):
			found = true
		case bytes.Equal(d, s1[:]):
		default:
			return fmt.Errorf("el catálogo trae otro archivo (resumen %x)", d)
		}
	}
	if !found {
		return fmt.Errorf("el catálogo no trae el INF de Dopler (%d resúmenes)", len(digests))
	}
	return nil
}
