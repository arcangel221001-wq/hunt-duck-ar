// Package elevate pide permiso de administrador (el aviso de «Control de
// cuentas de usuario» de Windows) para ejecutar una orden.
package elevate

import "errors"

// ErrCanceled: no se dio permiso (se tocó «No» en el aviso).
var ErrCanceled = errors.New("Windows no dio permiso de administrador")

// ErrTimeout: la orden con permiso de administrador no terminó a tiempo.
var ErrTimeout = errors.New("la orden con permiso de administrador no terminó a tiempo")
