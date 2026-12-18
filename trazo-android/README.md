# Trazo para Android

La app de Android de **Trazo**, el estudio de dibujo y edición de fotos de la carpeta [`../trazo`](../trazo).

## Cómo está hecha

- **Una capa nativa mínima en Kotlin** (`app/src/main/java/…/trazo/`): una sola pantalla con un `WebView` que muestra la app web incluida en el APK. Kotlin es el lenguaje que Google recomienda para Android y evita por diseño los errores de valores nulos.
- **El motor de dibujo es el mismo de la versión web**, ya probado: pinceles, capas, filtros, importación de pinceles `.abr`, dibujo 3D, gestos configurables, menú radial y rechazo de la palma. El lienzo se dibuja con la GPU y el modo 3D usa WebGL 2, que el WebView de Android ofrece en casi todos los dispositivos con Android 10 o más reciente (si falta, Trazo lo avisa y el resto de la app funciona igual).
- **Sin conexión**: los archivos se sirven desde `https://appassets.androidplatform.net/assets/` con `WebViewAssetLoader`. Es un origen seguro, así que el guardado en el dispositivo (IndexedDB), los workers y las fuentes funcionan igual que en el navegador.
- **Pocas dependencias**: solo AndroidX `activity`, `core` y `webkit`. Sin anuncios, sin analítica, sin permisos de almacenamiento.

| Archivo | Qué hace |
|---|---|
| `MainActivity.kt` | Pantalla de la app: márgenes de las barras del sistema, botón «Atrás», selector de archivos, pantalla completa, recuperación si Android cierra el proceso del lienzo o la app (vuelve al lienzo si estabas dibujando y, si no, a la pantalla de inicio). |
| `TrazoBridge.kt` | Lo que la página puede pedirle a Android (`window.TrazoAndroid`): guardar en *Imágenes › Trazo* (imágenes) o *Descargas › Trazo* (proyectos `.trazo` y modelos 3D `.glb`) con MediaStore, compartir con el menú de Android, versión y pantalla completa. |
| `Salidas.kt` | Recibe por trozos los archivos que la página exporta. |
| `Archivos.kt` | Reglas de nombres y tipos de archivo. |
| `app/src/test/…` | Pruebas unitarias de `Archivos` y `Salidas` (se ejecutan en la JVM). |
| `play/` | Ícono, gráfico destacado, capturas y texto de la ficha de Google Play. |

### Puente con la página

La página detecta `window.TrazoAndroid` y entonces:

| Método | Uso |
|---|---|
| `begin(nombre, tipo, modo)` | Empieza un archivo; `modo` es `save` (guardar) o `share` (compartir). Devuelve un id. |
| `chunk(id, base64)` | Agrega un trozo del archivo (la página manda trozos de 768 KB). |
| `end(id)` | Termina: guarda o comparte y devuelve el mensaje para mostrar (si empieza con `error`, falló). |
| `abort(id)` | Descarta el archivo. |
| `setImmersive(activo)` | Oculta o muestra las barras del sistema. |
| `setEditor(activo)` | La página avisa si muestra el lienzo (`true`) o la pantalla de inicio (`false`); Android lo recuerda para abrir `index.html?reanudar=1` si recrea la app. |
| `version()` | Versión de la app. |

Android llama además a `trazoBack()` cuando tocas «Atrás» (la página cierra lo que esté abierto, luego vuelve a la pantalla de inicio; desde el inicio, la app pasa al fondo) y a `trazoFlush()` al pasar la app al fondo, para guardar lo pendiente.

## Compilar

Requisitos: JDK 17 o más reciente y el Android SDK con la plataforma 37 y build-tools 37 (o Android Studio, que los instala solo).

```sh
./gradlew test lint          # pruebas y revisión estática
./gradlew bundleRelease      # app/build/outputs/bundle/release/app-release.aab (para Google Play)
./gradlew assembleRelease    # app/build/outputs/apk/release/app-release.apk (para instalar directo)
```

La app web se copia de `../trazo` en cada compilación: si cambias la web, vuelve a compilar.

### Firma

Google Play pide que el AAB esté firmado con tu **llave de subida**:

1. Crea la llave una sola vez (te pedirá una contraseña):
   ```sh
   keytool -genkeypair -v -keystore trazo-subida.jks -alias subida -keyalg RSA -keysize 4096 -validity 10000 -storetype PKCS12 -dname "CN=Trazo"
   ```
2. Copia `keystore.properties.example` como `keystore.properties` y completa la ruta y las contraseñas.
3. Compila. Sin `keystore.properties`, la versión release sale sin firmar.

`keystore.properties`, `*.jks` y `*.keystore` están en `.gitignore`: **nunca los subas al repositorio** y guarda una copia de la llave en un lugar seguro.

## Subir a Google Play

1. En [Play Console](https://play.google.com/console) crea la app (nombre «Trazo», idioma español, app gratuita).
2. Deja activada la **firma de apps de Google Play** (Play App Signing): Google guarda la llave final y tú solo usas la llave de subida.
3. Sube `app-release.aab` a una prueba (interna o cerrada). Las cuentas personales creadas después del 13 de noviembre de 2023 deben hacer una prueba cerrada con al menos 12 personas durante 14 días seguidos antes de publicar en producción.
4. Completa la ficha con lo que está en [`play/ficha.md`](play/ficha.md): textos, imágenes, seguridad de los datos («no recopila datos»), clasificación de contenido y política de privacidad.
5. Para cada actualización, sube `versionCode` y `versionName` en `app/build.gradle.kts`.

Requisito vigente: Google Play pide que las apps nuevas y las actualizaciones apunten a Android 16 (API 36). Esta app usa `targetSdk = 36`.

## Instalar el APK directamente

Copia `app-release.apk` a la tableta, ábrelo y permite «Instalar apps desconocidas» para la app con la que lo abriste. Si después instalas Trazo desde Google Play, primero tendrás que desinstalar esta versión (las firmas son distintas) y eso borra los dibujos guardados en la app: exporta antes los que quieras conservar como proyecto `.trazo`.
