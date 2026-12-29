# Publicar y vender Doppel en Google Play

Esta guía va en orden: de crear la cuenta de desarrollador a tener Doppel a la venta.
Lo técnico ya está hecho. Los pasos que siguen los tienes que hacer tú, porque piden tu
identidad, tu pago o tu firma.

**Lo que ya está listo**

- **App 1.6.0** (`versionCode` 8), lista para Google Play:
  - Apunta a Android 16 (API 36), como exige Play.
  - Prueba gratis de 3 días desde la primera conexión con la PC y compra única con
    Google Play Billing 8 (producto `doppel_completo`).
  - En *Ajustes → Acerca de Doppel*: sitio, política de privacidad, soporte y licencias.
- **`doppel.aab`**: el App Bundle que se sube a Play, firmado con tu **llave de subida**.
  La llave y su contraseña te llegaron aparte. No están en el repositorio y nunca deben estarlo.
- **Ficha de la tienda** en `play/`: textos (`FICHA.md`), icono de 512 px, gráfico
  destacado y capturas de teléfono y de tableta.
- **Sitio y política de privacidad** en `sitio/`, para el repositorio `doppel` con GitHub Pages.
- **Programa de la PC 1.5.0**: si la tableta no tiene Doppel, abre Google Play en ella.

---

## 0. Guarda la llave de subida (hoy mismo)

- [ ] Guarda `doppel-subida.p12` y el archivo con su contraseña en **dos lugares**. Por
  ejemplo, una memoria USB y tu Google Drive personal.
- [ ] No la subas a GitHub ni la compartas. Con ella se firman todas las versiones que
  subas a Play.

Si algún día la pierdes o alguien más la obtiene, no se pierde la app. En Play Console,
*Prueba y lanzamiento → Configuración → Integridad de la app → Firma de apps*, pide
**restablecer la llave de subida**. Google tarda unos días.

## 1. Cuenta de desarrollador (una sola vez)

- [ ] Entra a <https://play.google.com/console/signup> con la cuenta de Google con la que
  vas a vender y elige una cuenta **personal**.
- [ ] Paga la cuota única de **25 USD**.
- [ ] Verifica tu identidad (identificación oficial) y tu teléfono. Google también pide
  verificar que tienes un dispositivo Android con la app *Google Play Console*.
- [ ] Como correo de contacto público pon `arcangel221001@gmail.com` (el mismo de la app y la
  política de privacidad).
- [ ] Crea tu **perfil de pagos**: *Configuración → Perfil de pagos*, con tu cuenta bancaria
  y tus datos fiscales. Sin él no se pueden crear productos de pago.

> Las cuentas personales nuevas deben hacer una **prueba cerrada con al menos 12
> personas durante 14 días** antes de poder publicar (paso 6). Empieza a juntar testers desde
> ahora.

## 2. Crear la app

*Inicio → Crear app*:

| Campo | Qué poner |
|---|---|
| Nombre de la app | `Doppel: tableta de dibujo` |
| Idioma predeterminado | Español (Latinoamérica) – es-419 |
| App o juego | App |
| Gratis o de pago | **Gratis** (la venta es dentro de la app; una app gratis no puede volverse de pago) |
| Declaraciones | Acepta las políticas y las leyes de exportación de EE. UU. |

## 3. Contenido de la app

En *Política → Contenido de la app* (o en la lista de *Configura tu app* del Panel):

| Sección | Respuesta |
|---|---|
| Política de privacidad | `https://arcangel221001-wq.github.io/doppel/privacidad.html` (antes activa el sitio, paso 8) |
| Acceso a la app | Toda la funcionalidad está disponible sin acceso especial (no hay cuentas) |
| Anuncios | No, mi app no contiene anuncios |
| Clasificación de contenido | Cuestionario IARC. Categoría: la de herramientas o «todos los demás tipos de apps». Responde **No** a todo (no hay violencia, chat, compras de objetos aleatorios…). Sale «Para todos» o PEGI 3 |
| Público objetivo | 13 a 15, 16 a 17 y 18 o más. ¿Atrae a niños? **No** |
| Apps de noticias, salud, gobierno y funciones financieras | No / Ninguna |

### Seguridad de los datos

Doppel no manda nada al desarrollador. Pero la biblioteca de compras de Google (Google
Play Billing), que va dentro de la app, envía a Google diagnósticos técnicos de las compras.
Play pide declarar lo que recopilan las bibliotecas. Lo más seguro es declararlo así:

| Pregunta | Respuesta |
|---|---|
| ¿Tu app recopila o comparte alguno de los tipos de datos del usuario? | **Sí** |
| ¿Todos los datos se encriptan en tránsito? | **Sí** |
| ¿Cómo crean cuenta los usuarios? | Mi app no permite crear cuentas |
| ¿Los usuarios pueden pedir que se borren sus datos? | No (el desarrollador no guarda datos; la compra queda en la cuenta de Google del usuario) |

Tipos de datos:

| Tipo | ¿Se recopila? | ¿Se comparte? | ¿Efímero? | ¿Obligatorio? | Para qué |
|---|---|---|---|---|---|
| Información financiera → **Historial de compras** | Sí | No | No | Obligatorio | Funcionalidad de la app |
| Información y rendimiento de la app → **Diagnóstico** | Sí | No | No | Obligatorio | Estadísticas |

Lo que la tableta manda a **tu propia PC** (lápiz, toques, la imagen de la pantalla) no
llega al desarrollador ni a nadie más, así que no se declara. La política de privacidad lo
explica. Si Google pide otra cosa en la revisión, contesta lo que pida. Las respuestas se
pueden cambiar cuando quieras.

### Estado de comerciante (Unión Europea)

Play pide declarar si eres **comerciante** («trader») según la ley de la UE. Si vendes la app,
lo eres, y en la UE se publican tu dirección y tu teléfono. Si no quieres publicarlos, en
*Países y regiones* (paso 7) deja fuera los países de la Unión Europea.

## 4. Ficha de la tienda

*Crecimiento → Presencia en la tienda → Ficha principal de Play Store*: copia los textos
de [`play/FICHA.md`](play/FICHA.md) y sube las imágenes de `play/`:

- [ ] Icono: `play/icono-512.png`
- [ ] Gráfico destacado: `play/grafico-destacado.png`
- [ ] Capturas de teléfono: `play/capturas/telefono/` (las 6)
- [ ] Capturas de tableta de 7 y de 10 pulgadas: `play/capturas/tableta/` (las 6, en las dos)
- [ ] En *Configuración de la tienda*: categoría **Arte y diseño**, correo y sitio web.

## 5. Primera subida: prueba interna

1. *Prueba y lanzamiento → Pruebas → Prueba interna → Testers*: crea una lista de correos
   con tu cuenta (y la de quien quieras).
2. *Crear versión*. Si pregunta por la firma, elige **la llave de firma de apps generada
   por Google** (Firma de apps de Google Play). Tu `doppel-subida.p12` queda como llave de subida.
3. Sube `doppel.aab`. Como notas de la versión usa las de `FICHA.md`. Guarda y envía a revisión.
4. Copia el **enlace para participar**, ábrelo en la tableta con tu cuenta, acepta e instala
   Doppel **desde Google Play**. Si tenías el APK de GitHub, desinstálalo antes: tiene otra
   firma.

### El producto «Doppel completo»

Se crea después de la primera subida, porque Play necesita ver que la app tiene compras.
Ve a *Monetizar con Play → Productos → Productos únicos* (o *Productos integrados en la app*)
y crea el producto:

| Campo | Qué poner |
|---|---|
| ID del producto | `doppel_completo`. **Exactamente así**: la app busca ese nombre y no se puede cambiar después |
| Nombre | Doppel completo |
| Descripción | Desbloquea Doppel para siempre: pago único, sin suscripción ni anuncios. |
| Opción de compra | Una de tipo **Comprar**. Si Play pregunta, compatible con versiones anteriores |
| Precio | El que decidas (por ejemplo, 99 MXN). Play propone el precio en las demás monedas |

Después, **actívalo**. La app muestra el precio que da Google Play, en la moneda de cada persona.

### Probar la compra sin pagar

- [ ] *Configuración → Pruebas de licencias*: agrega tu cuenta y la de tus testers. Ellos
  ven tarjetas de prueba («Tarjeta de prueba, siempre se aprueba») y no se les cobra.
- [ ] En la tableta, conecta con la PC: la prueba de 3 días empieza.
- [ ] Toca *Comprar Doppel completo* y paga con la tarjeta de prueba: sale «¡Gracias!» y el
  aviso de la prueba desaparece.
- [ ] Con «Tarjeta de prueba, se aprueba más tarde» la compra queda **pendiente** y la app
  espera la confirmación.
- [ ] Reembolso: en *Gestión de pedidos*, reembolsa la compra de prueba. Al volver a abrir
  Doppel (o con *Ya la compré*), la app vuelve a la prueba gratis o, si ya terminó, pide comprar.

Si la app dice *«Esta copia de Doppel no viene de Google Play…»*, la instalaste de otro
lado: instálala con el enlace de prueba. Si dice que el producto no está disponible, revisa
que `doppel_completo` esté activo y espera unas horas después de la primera subida.

## 6. Prueba cerrada: 12 personas, 14 días

Es obligatoria para cuentas personales nuevas antes de publicar.

1. *Prueba cerrada → Crear pista*. Sube el mismo `doppel.aab` (o promueve la versión de la
   prueba interna).
2. Agrega a los testers con una lista de correos o un grupo de Google. Necesitas **al menos
   12 que acepten el enlace e instalen Doppel**, y que la sigan teniendo **14 días seguidos**.
   Agrégalos también en *Pruebas de licencias* para que puedan comprar sin pagar.
3. Pídeles que la usen de verdad: conectar, dibujar, la rueda… y que te escriban lo que
   falle. Google pregunta por eso al pedir producción.
4. Pasados los 14 días: *Panel → Solicitar acceso a producción* y contesta el cuestionario.

## 7. Producción

1. *Producción → Países y regiones*: elige dónde vender (por ejemplo, México y Latinoamérica;
   ver *Estado de comerciante* arriba).
2. *Crear versión* → promueve la versión probada → *Enviar a revisión*. La revisión tarda de
   unas horas a varios días.
3. Cuando esté publicada, el botón del sitio y el programa de la PC ya llevan a la ficha:
   `https://play.google.com/store/apps/details?id=com.doppel.tableta`.

## 8. El sitio y el programa de la PC

- **Sitio**: el repositorio `doppel` es público y tiene GitHub Pages con la fuente *GitHub
  Actions* (*Settings → Pages*). Su flujo `publicar.yml` publica el sitio cada vez que cambia
  `main`, en `https://arcangel221001-wq.github.io/doppel/`. Revisa que abran la página y
  `privacidad.html` antes de ponerlas en Play Console.
- **Programa de la PC**: el sitio lo descarga de la última versión publicada en GitHub
  (*Releases*). Para publicar una, en el repositorio `hunt-duck-ar`:
  1. *Releases → Draft a new release*.
  2. En *Choose a tag* escribe `doppel-vX.Y.Z` (por ejemplo, `doppel-v1.5.0`) y elige
     *Create new tag … on publish*.
  3. En *Target* elige la rama donde está Doppel (`claude/vibrant-hawking-gt2974`, o `main`
     si ya la uniste). Con `main` sin Doppel, la versión se queda sin programas.
  4. Título `Doppel X.Y.Z`. Como descripción: «Programa de Doppel para la PC (Windows, Linux
     y macOS). La app de la tableta se instala desde Google Play.» Toca *Publish release*.

  En unos 10 minutos, GitHub Actions compila, prueba y adjunta los programas (lo mismo pasa
  si subes la etiqueta con git). La app ya no se adjunta: su canal es Google Play.

## 9. Versiones nuevas

1. En `android/app/build.gradle.kts` sube `versionCode` en 1 (Play no acepta repetirlo) y
   cambia `versionName`.
2. Arma el App Bundle firmado con tu llave de subida. Hay dos formas:
   - **En tu PC** (JDK 17 o posterior y el SDK de Android):
     ```sh
     cd doppel/android
     DOPPEL_UPLOAD_KEYSTORE=/ruta/doppel-subida.p12 DOPPEL_UPLOAD_PASSWORD='la contraseña' ./gradlew bundleRelease
     # queda en app/build/outputs/bundle/release/app-release.aab
     ```
   - **En GitHub Actions**: en el repositorio, *Settings → Secrets and variables → Actions*,
     crea dos secretos. `DOPPEL_UPLOAD_KEYSTORE_B64` lleva el contenido de
     `doppel-subida.p12.base64.txt` y `DOPPEL_UPLOAD_PASSWORD` la contraseña. Desde entonces,
     cada ejecución del flujo **Doppel** deja el artefacto `android-aab-google-play`
     (`doppel.aab`).
3. Súbelo en una versión nueva (prueba interna primero, luego producción).

Sin la llave, `./gradlew bundleRelease` se niega a armar el App Bundle. Así nunca se sube a
Play uno firmado con la llave pública del repositorio. `assembleRelease` sigue dando un
APK de prueba firmado con esa llave pública, para instalarlo a mano.

## 10. Fechas que cuidar

- **Google Play Billing 8** se acepta hasta el **31 de agosto de 2027**. Antes de esa fecha hay
  que pasar a la versión que pida Google.
- **API de destino**: cada año Google sube el mínimo, normalmente con fecha límite en agosto.
  Cuando toque Android 17 (API 37), Android ya no dejará fijar la orientación en tabletas. La
  opción de *Ajustes* para fijarla tendrá que cambiar.
- **Llave de subida**: válida hasta 2056.

## 11. Dinero e impuestos

- Google se queda con una comisión de cada venta (normalmente el 15 %). Te paga cada mes a
  la cuenta de tu perfil de pagos, cuando juntas el mínimo.
- Los ingresos se declaran ante el SAT. Pregunta a un contador qué régimen te conviene y cómo
  facturar. Los informes de *Informes financieros* de Play Console te sirven para eso.

## 12. Importante: el código es público

El repositorio `hunt-duck-ar` es público. Cualquiera puede ver el código de Doppel y compilarlo
sin pagar, prueba gratis incluida. Como no tiene archivo `LICENSE`, la ley no permite
redistribuirlo, pero técnicamente se puede. Si prefieres que no se vea, pasa el código de
Doppel a un repositorio **privado**: el flujo de GitHub Actions funciona igual. El sitio va
aparte, en `doppel`.
