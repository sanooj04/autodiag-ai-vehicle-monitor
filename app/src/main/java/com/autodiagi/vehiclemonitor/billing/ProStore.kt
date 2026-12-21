package com.autodiagi.vehiclemonitor.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.*
import com.autodiagi.vehiclemonitor.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.*
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

internal const val PRO_ID = "autodiag_pro_annually"
internal enum class Feature { DIAGNOSTICS, ALERTS, RECORDS, EXPORT, TANK_TREND }
internal data class Entitlements(val ownsPro: Boolean = false, val pending: Boolean = false,
    val price: String? = null, val message: String = "") {
    fun allows(feature: Feature) = feature != Feature.TANK_TREND || ownsPro
}
internal fun qualifies(ids: List<String>, purchased: Boolean, verified: Boolean) =
    purchased && verified && PRO_ID in ids

internal class ProStore(private val context: Context) : PurchasesUpdatedListener {
    private val status = MutableStateFlow(Entitlements())
    val state = status.asStateFlow()
    private var details: ProductDetails? = null
    private var connecting = false
    private val key by lazy {
        runCatching {
            KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(
                Base64.getDecoder().decode(BuildConfig.PLAY_PUBLIC_KEY)))
        }.getOrNull()
    }
    private val client by lazy {
        BillingClient.newBuilder(context).setListener(this)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection().build()
    }
    private fun note(text: String) { status.update { it.copy(message = text) } }
    fun refresh() {
        if (key == null) { note("Play purchase verification is not configured for this build."); return }
        if (client.isReady) { query(); return }
        if (connecting) return
        connecting = true
        client.startConnection(object: BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                connecting = false
                if (result.responseCode == BillingClient.BillingResponseCode.OK) query()
                else note("Google Play unavailable. Retry from Garage.")
            }
            override fun onBillingServiceDisconnected() { connecting = false; note("Play disconnected") }
        })
    }
    private fun query() {
        val type = BillingClient.ProductType.INAPP
        val product = QueryProductDetailsParams.Product.newBuilder().setProductId(PRO_ID).setProductType(type).build()
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()) { result, list ->
            details = list.productDetailsList.firstOrNull { it.productId == PRO_ID && result.responseCode == 0 }
            val offer = details?.oneTimePurchaseOfferDetailsList?.firstOrNull { it.rentalDetails == null }
            status.update { it.copy(price = offer?.formattedPrice) }
            if (offer == null) note("One-time product unavailable in this market or build")
        }
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { result, purchases ->
            if (result.responseCode == 0) reconcile(purchases) else note("Could not restore purchases. Retry.")
        }
    }
    private fun signed(purchase: Purchase) = runCatching {
        purchase.packageName == context.packageName && purchase.purchaseToken.isNotBlank() &&
            Signature.getInstance("SHA1withRSA").run {
                initVerify(requireNotNull(key))
                update(purchase.originalJson.toByteArray())
                verify(Base64.getDecoder().decode(purchase.signature))
            }
    }.getOrDefault(false)

    private fun reconcile(purchases: List<Purchase>) {
        val rows = purchases.filter { PRO_ID in it.products }
        val paid = rows.firstOrNull { qualifies(it.products, it.purchaseState == Purchase.PurchaseState.PURCHASED, signed(it)) }
        val pending = rows.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        status.update { it.copy(ownsPro = paid != null, pending = pending && paid == null,
            message = when {
                paid != null -> "Pro enabled"
                pending -> "Payment pending in Google Play"
                rows.isNotEmpty() -> "Purchase verification failed. Check Google Play."
                else -> "No active purchase found"
            }) }
        if (paid != null && !paid.isAcknowledged) {
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(paid.purchaseToken).build()) {
                if (it.responseCode != 0) note("Purchase acknowledgement pending. Retry restore while online.")
            }
        }
    }
    fun purchase(activity: Activity) {
        val item = details ?: return refresh()
        val offer = item.oneTimePurchaseOfferDetailsList?.firstOrNull { it.rentalDetails == null } ?: return
        if (state.value.ownsPro || state.value.pending || !client.isReady || key == null) return
        val params = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(item)
        offer.offerToken?.let { params.setOfferToken(it) }
        val result = client.launchBillingFlow(activity,BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(params.build())).build())
        if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) refresh()
        else if (result.responseCode != 0) note("Unable to open Google Play checkout")
    }
    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> { if (!purchases.isNullOrEmpty()) reconcile(purchases); refresh() }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> refresh()
            BillingClient.BillingResponseCode.USER_CANCELED -> note("Purchase cancelled")
            else -> note("Purchase not completed. Check Google Play.")
        }
    }
}
