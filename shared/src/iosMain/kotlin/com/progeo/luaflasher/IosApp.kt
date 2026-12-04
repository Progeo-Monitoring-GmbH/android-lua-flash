package com.progeo.luaflasher

import androidx.compose.ui.window.ComposeUIViewController
import com.progeo.core.i18n.ProGeoLanguages
import com.progeo.luaflasher.core.bundle.Ed25519Ios
import com.progeo.luaflasher.platform.AesGcm
import com.progeo.luaflasher.platform.AppBuild
import com.progeo.luaflasher.platform.IosCrypto
import com.progeo.luaflasher.platform.IosPlatform
import com.progeo.luaflasher.platform.toNSData
import platform.Foundation.NSData
import platform.UIKit.UIViewController
import kotlin.concurrent.Volatile

/**
 * What only Swift can do: CryptoKit (Ed25519 for the firmware signatures, AES-GCM for the
 * backup). The iOS app (iosApp/CryptoKitBridge.swift) implements it.
 */
interface CryptoKitBridge : AesGcm {
    /** Whether [signature] is an Ed25519 signature of [message] by the raw 32-byte [publicKey]. */
    fun ed25519Verify(publicKey: NSData, signature: NSData, message: NSData): Boolean
}

/** The iOS app's start: `IosApp.shared.start(crypto: CryptoKitBridgeImpl(), debug: ...)` in Swift. */
object IosApp {
    @Volatile
    private var graph: AppGraph? = null

    fun start(crypto: CryptoKitBridge, debug: Boolean) {
        if (graph != null) return
        IosCrypto.aesGcm = crypto
        Ed25519Ios.checker = Ed25519Ios.Checker { key, signature, message ->
            crypto.ed25519Verify(key.toNSData(), signature.toNSData(), message.toNSData())
        }
        AppBuild.debug = debug
        ProGeoLanguages.offered = setOf(ProGeoLanguages.ENGLISH, ProGeoLanguages.GERMAN)
        graph = AppGraph(IosPlatform()).also { it.start() }
    }

    internal fun graph(): AppGraph = graph ?: error("IosApp.start was not called")
}

/** The whole app as a view controller, for SwiftUI's UIViewControllerRepresentable. */
fun MainViewController(): UIViewController = ComposeUIViewController { App(IosApp.graph()) }
