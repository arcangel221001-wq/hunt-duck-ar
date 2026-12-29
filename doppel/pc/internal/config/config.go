// Package config guarda la identidad del servidor y las tabletas emparejadas.
package config

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"sync"
	"time"
)

// Device es una tableta emparejada.
type Device struct {
	ID       string    `json:"id"`
	Name     string    `json:"nombre"`
	Token    string    `json:"token"`
	Paired   time.Time `json:"emparejada"`
	LastSeen time.Time `json:"ultima_vez"`
}

// Config es el archivo config.json del servidor.
type Config struct {
	ServerID string   `json:"id_servidor"`
	Name     string   `json:"nombre,omitempty"`
	Devices  []Device `json:"tabletas"`
	// AutoStartDecided: ya se decidió el inicio automático (la primera vez se
	// activa solo; si la persona lo quita, no se vuelve a activar).
	AutoStartDecided bool `json:"inicio_automatico_decidido,omitempty"`
	// OldNameChecked: ya se miró lo que dejó en la PC «Dopler», el nombre
	// anterior de Doppel (se hace una sola vez).
	OldNameChecked bool `json:"revisado_dopler,omitempty"`

	mu   sync.Mutex
	path string
}

// DefaultPath es %APPDATA%\Doppel\config.json, ~/.config/Doppel/config.json o
// ~/Library/Application Support/Doppel/config.json.
func DefaultPath() string {
	dir, err := os.UserConfigDir()
	if err != nil {
		dir = "."
	}
	return filepath.Join(dir, "Doppel", "config.json")
}

// Load lee la configuración o crea una nueva con un id de servidor aleatorio.
func Load(path string) (*Config, error) {
	c := &Config{path: path}
	data, err := os.ReadFile(path)
	switch {
	case err == nil:
		if err := json.Unmarshal(data, c); err != nil {
			// Un archivo dañado no debe impedir usar Doppel: se respalda y se empieza de cero.
			_ = os.Rename(path, path+".dañado")
			c = &Config{path: path}
		}
	case errors.Is(err, os.ErrNotExist):
	default:
		return nil, err
	}
	if _, err := c.serverID(); err != nil {
		id := make([]byte, 16)
		if _, err := rand.Read(id); err != nil {
			return nil, err
		}
		c.ServerID = hex.EncodeToString(id)
		if err := c.Save(); err != nil {
			return nil, err
		}
	}
	return c, nil
}

func (c *Config) serverID() ([16]byte, error) {
	var out [16]byte
	b, err := hex.DecodeString(c.ServerID)
	if err != nil || len(b) != 16 {
		return out, fmt.Errorf("id de servidor inválido")
	}
	copy(out[:], b)
	return out, nil
}

// ID devuelve el identificador persistente del servidor.
func (c *Config) ID() [16]byte {
	c.mu.Lock()
	defer c.mu.Unlock()
	id, _ := c.serverID()
	return id
}

// AutoStartChosen dice si ya se decidió el inicio automático.
func (c *Config) AutoStartChosen() bool {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.AutoStartDecided
}

// ChooseAutoStart guarda que ya se decidió el inicio automático.
func (c *Config) ChooseAutoStart() error {
	c.mu.Lock()
	c.AutoStartDecided = true
	c.mu.Unlock()
	return c.Save()
}

// OldNameDone dice si ya se miró lo que dejó «Dopler», el nombre anterior.
func (c *Config) OldNameDone() bool {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.OldNameChecked
}

// TakeFromOld guarda que ya se miró lo que dejó «Dopler», el nombre anterior
// de Doppel, y toma de su configuración (si la hay) el nombre de la PC y, con
// autoStartOff, que la persona había quitado el inicio automático. Las
// tabletas no: la app de la tableta también es nueva y se empareja otra vez.
func (c *Config) TakeFromOld(old *Config, autoStartOff bool) error {
	c.mu.Lock()
	c.OldNameChecked = true
	if old != nil && c.Name == "" {
		c.Name = old.Name
	}
	if autoStartOff {
		c.AutoStartDecided = true
	}
	c.mu.Unlock()
	return c.Save()
}

// Read lee una configuración sin crearla ni cambiarla (la de «Dopler»).
func Read(path string) (*Config, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	c := &Config{path: path}
	if err := json.Unmarshal(data, c); err != nil {
		return nil, err
	}
	return c, nil
}

// Path devuelve la ruta del archivo.
func (c *Config) Path() string { return c.path }

// Save escribe el archivo de forma atómica y solo legible por el usuario.
func (c *Config) Save() error {
	c.mu.Lock()
	data, err := json.MarshalIndent(c, "", "  ")
	c.mu.Unlock()
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(c.path), 0o700); err != nil {
		return err
	}
	tmp := c.path + ".tmp"
	if err := os.WriteFile(tmp, append(data, '\n'), 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, c.path)
}

// Token devuelve el secreto de una tableta emparejada.
func (c *Config) Token(device [16]byte) ([32]byte, bool) {
	c.mu.Lock()
	defer c.mu.Unlock()
	var tok [32]byte
	id := hex.EncodeToString(device[:])
	for _, d := range c.Devices {
		if d.ID == id {
			b, err := hex.DecodeString(d.Token)
			if err != nil || len(b) != 32 {
				return tok, false
			}
			copy(tok[:], b)
			return tok, true
		}
	}
	return tok, false
}

// Pair registra (o renueva) una tableta y devuelve su nuevo secreto.
func (c *Config) Pair(device [16]byte, name string) ([32]byte, error) {
	var tok [32]byte
	if _, err := rand.Read(tok[:]); err != nil {
		return tok, err
	}
	now := time.Now().UTC().Truncate(time.Second)
	id := hex.EncodeToString(device[:])
	c.mu.Lock()
	found := false
	for i := range c.Devices {
		if c.Devices[i].ID == id {
			c.Devices[i].Token = hex.EncodeToString(tok[:])
			c.Devices[i].Name = name
			c.Devices[i].Paired = now
			c.Devices[i].LastSeen = now
			found = true
		}
	}
	if !found {
		c.Devices = append(c.Devices, Device{ID: id, Name: name, Token: hex.EncodeToString(tok[:]), Paired: now, LastSeen: now})
	}
	c.mu.Unlock()
	return tok, c.Save()
}

// Seen actualiza la última conexión (sin escribir el archivo a cada rato).
func (c *Config) Seen(device [16]byte, name string) {
	id := hex.EncodeToString(device[:])
	c.mu.Lock()
	changed := false
	for i := range c.Devices {
		if c.Devices[i].ID == id {
			if time.Since(c.Devices[i].LastSeen) > time.Hour || c.Devices[i].Name != name {
				c.Devices[i].LastSeen = time.Now().UTC().Truncate(time.Second)
				c.Devices[i].Name = name
				changed = true
			}
		}
	}
	c.mu.Unlock()
	if changed {
		_ = c.Save()
	}
}

// Forget borra todas las tabletas emparejadas.
func (c *Config) Forget() error {
	c.mu.Lock()
	c.Devices = nil
	c.mu.Unlock()
	return c.Save()
}

// List devuelve las tabletas emparejadas, la más reciente primero.
func (c *Config) List() []Device {
	c.mu.Lock()
	defer c.mu.Unlock()
	out := append([]Device(nil), c.Devices...)
	sort.Slice(out, func(i, j int) bool { return out[i].LastSeen.After(out[j].LastSeen) })
	return out
}
