package usb

import (
	"context"
	"time"
)

// Watcher vigila los dispositivos USB y avisa (una vez por conexión) de los
// que adb no va a poder usar.
type Watcher struct {
	// Notice recibe el aviso; se llama desde la gorrutina de Run.
	Notice func(d Device, n Notice)
	// Settle es cuánto debe durar un problema antes de avisar: al conectar
	// el cable, Windows tarda unos segundos en poner los controladores y la
	// tableta puede cambiar de modo USB.
	Settle time.Duration

	// Para las pruebas (nil = el sistema).
	Scan  func() ([]Device, error)
	Watch func(ctx context.Context, changed func()) error
}

type tracked struct {
	notice   Notice
	since    time.Time
	reported bool
}

// Run vigila hasta que se cancele ctx.
func (w *Watcher) Run(ctx context.Context) {
	scan, watch := w.Scan, w.Watch
	if scan == nil {
		scan = Scan
	}
	if watch == nil {
		watch = Watch
	}
	settle := w.Settle
	if settle <= 0 {
		settle = 4 * time.Second
	}
	changed := make(chan struct{}, 1)
	go func() {
		_ = watch(ctx, func() {
			select {
			case changed <- struct{}{}:
			default:
			}
		})
	}()
	state := map[string]*tracked{}
	for {
		pending := w.check(scan, state, settle)
		// Sin avisos pendientes basta con revisar de vez en cuando (por si el
		// sistema no avisó de algún cambio).
		wait := 10 * time.Second
		if pending {
			wait = settle / 4
		}
		select {
		case <-ctx.Done():
			return
		case <-changed:
			// Al conectar llegan varios avisos seguidos: se espera a que pasen.
			select {
			case <-ctx.Done():
				return
			case <-time.After(300 * time.Millisecond):
			}
		case <-time.After(wait):
		}
	}
}

// check revisa los dispositivos y avisa de los problemas que ya duraron
// settle; dice si queda alguno por avisar.
func (w *Watcher) check(scan func() ([]Device, error), state map[string]*tracked, settle time.Duration) (pending bool) {
	devs, err := scan()
	if err != nil {
		return false
	}
	now := time.Now()
	seen := map[string]bool{}
	for _, d := range devs {
		if !d.Android() {
			continue
		}
		seen[d.ID] = true
		n := NoticeFor(d)
		tr := state[d.ID]
		if tr == nil || tr.notice != n {
			tr = &tracked{notice: n, since: now}
			state[d.ID] = tr
		}
		if n == NoticeNone || tr.reported {
			continue
		}
		if now.Sub(tr.since) < settle {
			pending = true
			continue
		}
		tr.reported = true
		if w.Notice != nil {
			w.Notice(d, n)
		}
	}
	for id := range state {
		if !seen[id] {
			delete(state, id) // se desconectó: si vuelve, se avisa otra vez
		}
	}
	return pending
}
