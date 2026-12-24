# El motor se llama solo desde Kotlin; no hace falta conservar nada por reflexión.

# La versión completa llama al puente «TrazoAndroid» desde la página (por reflexión): sus métodos no se renombran.
-keepclassmembers class io.github.arcangel221001wq.trazo.FullStudio$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
# (y su anotación, que la WebView exige para mostrar cada método a la página)
-keepattributes RuntimeVisibleAnnotations
