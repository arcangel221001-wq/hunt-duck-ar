package com.doppel.tableta

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import com.doppel.tableta.license.License
import com.doppel.tableta.license.Store
import com.doppel.tableta.license.StoreListener
import com.doppel.tableta.license.Trial
import com.doppel.tableta.net.Wire
import com.doppel.tableta.ui.LicenseText
import com.doppel.tableta.ui.Links
import com.doppel.tableta.ui.MainActivity
import com.doppel.tableta.ui.SettingsActivity
import com.doppel.tableta.ui.TabletActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog

/** Google Play de mentiras: cuenta lo que se le pide y contesta cuando la prueba quiere. */
class FakeStore(private val price: String? = "MX$99.00") : Store {
    lateinit var listener: StoreListener
    var buys = 0
    var refreshes = 0

    override fun start(listener: StoreListener) {
        this.listener = listener
        listener.onPrice(price)
    }

    override fun buy(activity: Activity) {
        buys++
    }

    override fun refresh() {
        refreshes++
    }
}

/**
 * La prueba gratis de 3 días y la compra única: qué se ve en cada estado,
 * que sin prueba ni compra no se conecta, y que comprar desbloquea al momento.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LicenseTest {
    private val day = 24L * 60 * 60 * 1000
    private val t0 = 1_800_000_000_000L
    private var now = t0
    private lateinit var store: FakeStore
    private lateinit var license: License

    @Before
    fun setUp() {
        FreshCompose.install()
        ShadowChoreographer.setPaused(true)
        useLicense()
    }

    @After
    fun done() = FreshCompose.uninstall()

    /** Una licencia con reloj falso; lee lo guardado, como al abrir la app otra vez. */
    private fun useLicense(price: String? = "MX$99.00") {
        val prefs = DoppelApp.instance.getSharedPreferences(License.PREFS, Context.MODE_PRIVATE)
        license = License(prefs) { now }
        store = FakeStore(price)
        license.useStore(store)
        DoppelApp.instance.license = license
    }

    private fun idle(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(16L, left)
            FreshCompose.idle(step)
            left -= step
        }
    }

    private fun <T : Activity> open(cls: Class<T>, intent: Intent? = null, block: (T) -> Unit) {
        val ctl = (if (intent == null) Robolectric.buildActivity(cls) else Robolectric.buildActivity(cls, intent)).setup()
        try {
            idle(600)
            block(ctl.get())
        } finally {
            ShadowDialog.getLatestDialog()?.dismiss()
            ctl.pause().stop().destroy()
        }
    }

    private fun roots(v: View): List<ViewRootForTest> = buildList {
        fun walk(x: View) {
            if (x is ViewRootForTest) add(x)
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(v)
    }

    private fun dialog() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }

    private fun nodes(a: Activity): List<SemanticsNode> =
        roots(dialog()?.window?.decorView ?: a.window.decorView).flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }

    private fun nameOf(n: SemanticsNode): String = listOfNotNull(
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "),
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text },
    ).joinToString(" ").trim()

    private fun click(a: Activity, name: String) {
        val n = nodes(a).firstOrNull { SemanticsActions.OnClick in it.config && nameOf(it) == name }
        assertNotNull("no hay un control «$name»: ${nodes(a).map(::nameOf).filter { it.isNotEmpty() }}", n)
        n!!.config[SemanticsActions.OnClick].action!!.invoke()
        idle(400)
    }

    private fun shows(a: Activity, text: String) = nodes(a).any { nameOf(it).contains(text) }

    private fun texts(a: Activity) = nodes(a).map(::nameOf).filter { it.isNotEmpty() }

    /** La prueba empezó hace [daysAgo] días. */
    private fun trialStarted(daysAgo: Long) {
        val first = now - daysAgo * day
        val saved = now
        now = first
        license.onConnected()
        now = saved
        license.observe()
    }

    private fun startedTablet(a: Activity): String? = shadowOf(a).nextStartedActivity?.component?.className

    @Test
    fun beforeTheFirstConnectionItExplainsTheTrialAndConnects() {
        open(MainActivity::class.java) { a ->
            assertTrue(texts(a).toString(), shows(a, LicenseText.NOT_STARTED))
            assertTrue("se puede comprar desde ya", shows(a, LicenseText.buy("MX$99.00")))
            click(a, "Conectar por USB")
            assertEquals(TabletActivity::class.java.name, startedTablet(a))
            assertNull("sin aviso de compra", dialog())
        }
    }

    @Test
    fun duringTheTrialItSaysHowMuchIsLeft() {
        trialStarted(daysAgo = 1)
        open(MainActivity::class.java) { a ->
            assertTrue(texts(a).toString(), shows(a, "Te quedan 2 días."))
            click(a, "Conectar por USB")
            assertEquals(TabletActivity::class.java.name, startedTablet(a))
        }
    }

    @Test
    fun whenItEndsConnectingAsksToBuyAndBuyingUnlocks() {
        trialStarted(daysAgo = 4)
        assertFalse(license.canConnect())
        open(MainActivity::class.java) { a ->
            assertTrue(texts(a).toString(), shows(a, LicenseText.ENDED))
            click(a, "Conectar por USB")
            assertNull("no se conecta", startedTablet(a))
            assertNotNull("pide comprar", dialog())
            assertTrue(shows(a, LicenseText.ENDED_TITLE))

            click(a, LicenseText.buy("MX$99.00"))
            assertEquals("abre la compra de Google Play", 1, store.buys)

            // Google Play confirma la compra.
            store.listener.onPurchases(owned = true, pending = false, complete = false)
            idle(400)
            assertTrue(license.owned)
            assertTrue("da las gracias", shows(a, LicenseText.THANKS))
            click(a, "Listo")
            assertNull(dialog())
            assertFalse("la tarjeta de la prueba se va", shows(a, LicenseText.ENDED))

            click(a, "Conectar por USB")
            assertEquals(TabletActivity::class.java.name, startedTablet(a))
        }
        // Sigue comprada al abrir la app otra vez, aunque no haya internet.
        useLicense()
        assertTrue(license.owned)
        assertTrue(license.canConnect())
    }

    @Test
    fun aPendingPaymentWaitsForGoogle() {
        trialStarted(daysAgo = 5)
        open(MainActivity::class.java) { a ->
            store.listener.onPurchases(owned = false, pending = true, complete = true)
            idle(400)
            assertTrue(texts(a).toString(), shows(a, LicenseText.PENDING))
            assertFalse("no ofrece pagar dos veces", shows(a, LicenseText.buy("MX$99.00")))
            click(a, "Conectar por USB")
            assertNull("pendiente todavía no desbloquea", startedTablet(a))
            ShadowDialog.getLatestDialog()?.dismiss()
            idle(200)

            // Se confirmó el pago en efectivo.
            store.listener.onPurchases(owned = true, pending = false, complete = true)
            idle(400)
            assertTrue(license.canConnect())
        }
    }

    @Test
    fun alreadyBoughtRestoresAndARefundLocksAgain() {
        trialStarted(daysAgo = 10)
        open(MainActivity::class.java) { a ->
            val before = store.refreshes
            click(a, LicenseText.RESTORE)
            assertEquals("pregunta otra vez a Google Play", before + 1, store.refreshes)
            store.listener.onPurchases(owned = true, pending = false, complete = true)
            idle(400)
            assertTrue(license.owned)
        }
        // Una compra nueva que no es la lista completa no quita nada…
        store.listener.onPurchases(owned = false, pending = false, complete = false)
        assertTrue(license.owned)
        // …pero si la lista completa ya no la tiene (reembolso), se bloquea otra vez.
        store.listener.onPurchases(owned = false, pending = false, complete = true)
        assertFalse(license.owned)
        assertFalse(license.canConnect())
    }

    @Test
    fun theDrawingScreenStopsWhenTheTrialIsOver() {
        trialStarted(daysAgo = 3)
        val intent = TabletActivity.intent(DoppelApp.instance, "127.0.0.1", Wire.DEFAULT_PORT, "PC por USB")
        val ctl = Robolectric.buildActivity(TabletActivity::class.java, intent).setup()
        try {
            assertTrue("no se reconecta: vuelve a la pantalla principal", ctl.get().isFinishing)
            assertTrue("que muestra la compra", license.paywall)
        } finally {
            ctl.pause().stop().destroy()
        }
    }

    @Test
    fun withoutGooglePlayTheTrialStillWorksAndBuyingExplainsWhy() {
        val prefs = DoppelApp.instance.getSharedPreferences(License.PREFS, Context.MODE_PRIVATE)
        license = License(prefs) { now }
        DoppelApp.instance.license = license // sin tienda: como una tableta sin Google Play
        open(MainActivity::class.java) { a ->
            click(a, LicenseText.buy(null))
            assertTrue(texts(a).toString(), shows(a, "no tiene Google Play"))
            click(a, "Conectar por USB")
            assertEquals(TabletActivity::class.java.name, startedTablet(a))
        }
    }

    @Test
    fun settingsShowThePurchaseAndTheAboutLinks() {
        store.listener.onPurchases(owned = true, pending = false, complete = true)
        license.justBought = false
        open(SettingsActivity::class.java) { a ->
            assertTrue(texts(a).toString(), shows(a, LicenseText.OWNED))
            assertTrue(shows(a, "Acerca de Doppel"))
            click(a, "Política de privacidad")
            val view = shadowOf(a).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, view?.action)
            assertEquals(Links.PRIVACY, view?.dataString)
            click(a, "Escribir a soporte")
            assertEquals("mailto:${Links.CONTACT}", shadowOf(a).nextStartedActivity?.dataString)
            click(a, "Licencias")
            assertTrue(shows(a, "Apache License 2.0"))
        }
    }

    @Test
    fun resettingTheSettingsKeepsTheTrial() {
        trialStarted(daysAgo = 2)
        DoppelApp.instance.settings.resetAll()
        useLicense()
        assertEquals(Trial.LENGTH_MS - 2 * day, license.remainingMs())
    }
}
