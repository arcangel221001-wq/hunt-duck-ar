package com.doppel.tableta.license

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/** Dónde se compra Doppel completo. En la app, Google Play; en las pruebas, una tienda falsa. */
interface Store {
    /** Se conecta y avisa al [StoreListener] el precio y si ya está comprado. */
    fun start(listener: StoreListener)

    /** Abre la compra. Si no se puede abrir, lo dice por [StoreListener.onProblem]. */
    fun buy(activity: Activity)

    /** Vuelve a preguntar qué compró esta cuenta («Ya la compré»). */
    fun refresh()
}

/** Lo que avisa la tienda; siempre en el hilo principal. */
interface StoreListener {
    /** El precio con su moneda («MX$99.00»), o null si la tienda aún no tiene el producto. */
    fun onPrice(price: String?)

    /**
     * Lo que la tienda sabe de esta cuenta. [complete] dice si es la lista
     * completa de compras (no solo una compra nueva): solo entonces «no está»
     * significa que no la compró o que se reembolsó.
     */
    fun onPurchases(owned: Boolean, pending: Boolean, complete: Boolean)

    /** Algo impidió comprar; null cuando ya se resolvió. */
    fun onProblem(message: String?)
}

/** Para tabletas sin Google Play (y las pruebas que no compran): la prueba gratis sigue igual. */
object NoStore : Store {
    private var listener: StoreListener? = null

    override fun start(listener: StoreListener) {
        this.listener = listener
    }

    override fun buy(activity: Activity) {
        listener?.onProblem(NO_PLAY)
    }

    override fun refresh() = Unit

    const val NO_PLAY = "Esta tableta no tiene Google Play: para comprar Doppel hace falta la app instalada desde Google Play."
}

/**
 * Google Play Billing: una compra única, [PRODUCT_ID], que se crea en Play
 * Console (Monetizar → Productos → Productos únicos). Los pagos pendientes
 * (por ejemplo, en efectivo en una tienda) desbloquean Doppel cuando Google
 * los confirma. Cada compra se confirma (acknowledge) para que Google no la
 * reembolse a los 3 días.
 */
class PlayStore(context: Context) : Store, PurchasesUpdatedListener {
    private val main = Handler(Looper.getMainLooper())
    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()
    private var listener: StoreListener? = null
    private var product: ProductDetails? = null
    private var connecting = false

    override fun start(listener: StoreListener) {
        this.listener = listener
        connect()
    }

    private fun connect() {
        if (client.isReady) {
            queryProduct()
            refresh()
            return
        }
        if (connecting) return
        connecting = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                main.post {
                    connecting = false
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        problem(null)
                        queryProduct()
                        refresh()
                    } else {
                        problem(describe(result))
                    }
                }
            }

            // Con la reconexión automática, el siguiente pedido vuelve a conectar.
            override fun onBillingServiceDisconnected() = Unit
        })
    }

    private fun queryProduct() {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build(),
                ),
            )
            .build()
        client.queryProductDetailsAsync(params) { result, details ->
            main.post {
                if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                    problem(describe(result))
                    return@post
                }
                product = details.productDetailsList.firstOrNull { it.productId == PRODUCT_ID }
                listener?.onPrice(product?.oneTimePurchaseOfferDetails?.formattedPrice)
            }
        }
    }

    override fun refresh() {
        if (!client.isReady) {
            connect()
            return
        }
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        client.queryPurchasesAsync(params) { result, purchases ->
            main.post {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    handle(purchases, complete = true)
                } else {
                    problem(describe(result))
                }
            }
        }
    }

    override fun buy(activity: Activity) {
        val details = product
        if (details == null) {
            problem(if (client.isReady) NOT_FOUND else describe(null))
            connect()
            return
        }
        val offer = details.oneTimePurchaseOfferDetails
        val item = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .apply { offer?.offerToken?.let { setOfferToken(it) } }
            .build()
        val flow = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(item)).build()
        val result = client.launchBillingFlow(activity, flow)
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> problem(null)
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> refresh()
            else -> problem(describe(result))
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        main.post {
            when (result.responseCode) {
                BillingClient.BillingResponseCode.OK -> handle(purchases.orEmpty(), complete = false)
                BillingClient.BillingResponseCode.USER_CANCELED -> Unit
                BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> refresh()
                else -> problem(describe(result))
            }
        }
    }

    private fun handle(purchases: List<Purchase>, complete: Boolean) {
        val mine = purchases.filter { PRODUCT_ID in it.products }
        val bought = mine.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val pending = bought == null && mine.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        if (bought != null && !bought.isAcknowledged) acknowledge(bought)
        listener?.onPurchases(owned = bought != null, pending = pending, complete = complete)
    }

    private fun acknowledge(p: Purchase) {
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()
        // Si falla (sin internet), la próxima vez que se abra Doppel se vuelve a intentar.
        client.acknowledgePurchase(params) { }
    }

    private fun problem(message: String?) = listener?.onProblem(message)

    companion object {
        /** El ID del producto en Play Console: tiene que ser exactamente este. */
        const val PRODUCT_ID = "doppel_completo"

        const val NOT_FOUND = "Google Play todavía no tiene la compra de Doppel. Si acabas de publicarla, espera unas horas y vuelve a intentarlo."

        fun describe(result: BillingResult?): String = when (result?.responseCode) {
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ->
                "Google Play no deja comprar en esta tableta. Revisa que tenga una cuenta de Google en Play Store y que Play Store esté actualizada."
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE, BillingClient.BillingResponseCode.NETWORK_ERROR ->
                "No hay conexión con Google Play. Revisa el internet de la tableta y vuelve a intentarlo."
            BillingClient.BillingResponseCode.ITEM_UNAVAILABLE -> NOT_FOUND
            BillingClient.BillingResponseCode.DEVELOPER_ERROR ->
                "Esta copia de Doppel no viene de Google Play, así que no puede comprarse. Instala Doppel desde Google Play."
            null -> "Conectando con Google Play… vuelve a intentarlo en un momento."
            else -> "Google Play no pudo completar la compra (código ${result.responseCode}). Vuelve a intentarlo."
        }
    }
}
