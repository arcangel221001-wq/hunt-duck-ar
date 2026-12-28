package tray

// Item es una opción del menú del icono.
type Item struct {
	Label     string
	Checked   bool
	Disabled  bool
	Default   bool // en negrita: lo que hace el clic en el icono
	Separator bool
	Action    func()
}

// Options configura el icono.
type Options struct {
	Tip     string
	Menu    func() []Item // se arma cada vez que se abre el menú
	OnClick func()        // clic en el icono
	// OnEndSession: Windows está cerrando la sesión o apagándose.
	OnEndSession func()
}
