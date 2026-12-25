package com.dopler.tableta

import android.os.Looper
import android.view.Choreographer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.AndroidUiFrameClock
import androidx.compose.ui.platform.WindowRecomposerFactory
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import kotlinx.coroutines.Dispatchers
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * Compose con Robolectric, prueba tras prueba en la misma JVM.
 *
 * Compose guarda para siempre el Choreographer de la primera prueba que lo usa
 * (en AndroidUiDispatcher.Main), pero Robolectric crea uno nuevo en cada prueba
 * y, al terminarla, tira los mensajes pendientes. Desde la segunda prueba:
 * - ya no le llegan cuadros (ni recomposiciones ni animaciones): [install] da a
 *   cada ventana un recompositor con el Choreographer de la prueba en curso;
 * - si una prueba terminó con algo pendiente en ese despachador, se queda
 *   atascado para siempre, y con él el aviso de que cambió un estado escrito
 *   fuera de Compose (p. ej. `ui.wheelOpen = true` en la actividad): [idle]
 *   manda esos avisos él mismo, como hacen las pruebas de Compose.
 */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
object FreshCompose {
    fun install() {
        WindowRecomposerPolicy.setFactory { root ->
            root.createLifecycleAwareWindowRecomposer(Dispatchers.Main + AndroidUiFrameClock(Choreographer.getInstance()))
        }
    }

    fun uninstall() {
        WindowRecomposerPolicy.setFactory(WindowRecomposerFactory.LifecycleAware)
    }

    /** Deja pasar [ms] en el hilo principal, avisando antes y después los cambios de estado. */
    fun idle(ms: Long) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        Snapshot.sendApplyNotifications()
    }
}
