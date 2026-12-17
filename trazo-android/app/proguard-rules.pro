# La página llama a estos métodos por su nombre (window.TrazoAndroid): no se renombran
# ni se quitan, y conservan la anotación @JavascriptInterface que WebView exige.
-keepattributes RuntimeVisibleAnnotations
-keepclassmembers class io.github.arcangel221001wq.trazo.TrazoBridge {
    @android.webkit.JavascriptInterface <methods>;
}
