package main

import (
	"io"
	"io/fs"
	"os"
	"path/filepath"
	"time"

	"doppel/internal/autostart"
	"doppel/internal/config"
	"doppel/internal/instance"
	"doppel/internal/server"
)

// Doppel se llamaba «Dopler» hasta la versión 1.3.0 del programa de la PC.
// Al abrirse con la configuración de siempre, Doppel toma su lugar:
//
//   - Cierra el Dopler abierto (junto al reloj o en su ventana): los dos
//     usarían el mismo puerto y el mismo cable.
//   - Quita el inicio automático de Dopler, si esta copia de Doppel puede
//     poner el suyo (no está en una carpeta temporal).
//   - Una sola vez: toma de su configuración el nombre de la PC y si la
//     persona había quitado el inicio automático, y copia su adb (así no se
//     descarga otra vez).
//
// El controlador USB, la regla de udev y la regla del firewall de Dopler se
// reconocen en sus paquetes (usbdriver y firewall).
const oldName = "Dopler"

// oldConfigDir es la carpeta de configuración de Dopler, junto a la de Doppel
// (%APPDATA%\Dopler, ~/.config/Dopler o ~/Library/Application Support/Dopler).
func oldConfigDir(cfgPath string) string {
	return filepath.Join(filepath.Dir(filepath.Dir(cfgPath)), oldName)
}

// oldCloseTimeout: cuánto se espera a que Dopler se cierre.
var oldCloseTimeout = 15 * time.Second

// takeOverFromOld hace lo de arriba. realInstall: esta copia de Doppel puede
// abrirse sola al iniciar sesión.
func takeOverFromOld(con *console, cfg *config.Config, realInstall bool) {
	dir := oldConfigDir(cfg.Path())
	if fi, err := os.Stat(dir); err != nil || !fi.IsDir() {
		if !cfg.OldNameDone() {
			_ = cfg.TakeFromOld(nil, false)
		}
		return
	}
	switch open, err := instance.CloseOld(dir, oldCloseTimeout); {
	case open && err == nil:
		con.Logf("Se cerró Dopler (el nombre anterior de Doppel): ahora Doppel recibe a la tableta.")
	case open:
		con.Logf("Dopler (el nombre anterior de Doppel) sigue abierto y no se pudo cerrar (%v). Ciérralo para que no choque con Doppel (en Windows: clic derecho en su icono junto al reloj → Salir).", err)
	}
	old := autostart.GetOld()
	if !cfg.OldNameDone() {
		oc, _ := config.Read(filepath.Join(dir, "config.json"))
		// Si la persona había quitado el inicio automático de Dopler, Doppel
		// tampoco lo pone solo.
		off := oc != nil && oc.AutoStartDecided && !old.Enabled
		if err := cfg.TakeFromOld(oc, off); err != nil {
			con.Logf("No se pudo guardar la configuración: %v", err)
		}
		switch copied, err := copyADB(server.LocalADBDir(filepath.Join(dir, "config.json")), server.LocalADBDir(cfg.Path())); {
		case err != nil:
			con.Logf("No se pudo copiar el adb de Dopler (%v): Doppel lo descarga cuando haga falta.", err)
		case copied:
			con.Logf("Se copió el adb que había descargado Dopler.")
		}
	}
	if old.Enabled && realInstall {
		if err := autostart.DisableOld(); err != nil {
			con.Logf("Inicio automático: no se pudo quitar el de Dopler (%s): %v", old.Where, err)
		} else {
			con.Logf("Inicio automático: se quitó el de Dopler (el nombre anterior de Doppel).")
		}
	}
}

// copyADB copia el adb que descargó Dopler, si Doppel no tiene uno. Copia en
// una carpeta aparte y la renombra al final: una copia a medias no queda.
func copyADB(src, dst string) (bool, error) {
	if _, err := os.Stat(dst); err == nil {
		return false, nil
	}
	if fi, err := os.Stat(src); err != nil || !fi.IsDir() {
		return false, nil
	}
	tmp := dst + ".copiando"
	_ = os.RemoveAll(tmp)
	if err := copyTree(src, tmp); err != nil {
		_ = os.RemoveAll(tmp)
		return false, err
	}
	if err := os.Rename(tmp, dst); err != nil {
		_ = os.RemoveAll(tmp)
		return false, err
	}
	return true, nil
}

// copyTree copia carpetas y archivos (los enlaces no hacen falta para adb).
func copyTree(src, dst string) error {
	return filepath.WalkDir(src, func(p string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		rel, err := filepath.Rel(src, p)
		if err != nil {
			return err
		}
		out := filepath.Join(dst, rel)
		switch {
		case d.IsDir():
			return os.MkdirAll(out, 0o755)
		case d.Type().IsRegular():
			return copyFile(p, out)
		}
		return nil
	})
}

func copyFile(src, dst string) error {
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	defer in.Close()
	fi, err := in.Stat()
	if err != nil {
		return err
	}
	out, err := os.OpenFile(dst, os.O_WRONLY|os.O_CREATE|os.O_EXCL, fi.Mode().Perm())
	if err != nil {
		return err
	}
	if _, err := io.Copy(out, in); err != nil {
		out.Close()
		return err
	}
	return out.Close()
}
