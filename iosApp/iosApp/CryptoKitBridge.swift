import CryptoKit
import Foundation
import Shared

/// CryptoKit for the Kotlin app: Kotlin/Native cannot call Swift-only APIs.
/// - Ed25519 checks the signatures of firmware bundles and releases (nothing unsigned is installed).
/// - AES-GCM encrypts and decrypts the backup file.
final class CryptoKitBridgeImpl: NSObject, CryptoKitBridge {
    func ed25519Verify(publicKey: Data, signature: Data, message: Data) -> Bool {
        guard let key = try? Curve25519.Signing.PublicKey(rawRepresentation: publicKey) else { return false }
        return key.isValidSignature(signature, for: message)
    }

    /// Ciphertext followed by the 16-byte tag (as javax.crypto on Android).
    func seal(key: Data, iv: Data, plain: Data, aad: Data) -> Data {
        // Key (32 bytes) and IV (12 bytes) come from the app itself: a failure is a bug.
        let box = try! AES.GCM.seal(plain, using: SymmetricKey(data: key), nonce: AES.GCM.Nonce(data: iv), authenticating: aad)
        return box.ciphertext + box.tag
    }

    /// The plain text, or nil if the data was changed or the key is wrong.
    func open(key: Data, iv: Data, data: Data, aad: Data) -> Data? {
        guard data.count >= 16, let nonce = try? AES.GCM.Nonce(data: iv) else { return nil }
        guard let box = try? AES.GCM.SealedBox(nonce: nonce, ciphertext: data.dropLast(16), tag: data.suffix(16)) else { return nil }
        return try? AES.GCM.open(box, using: SymmetricKey(data: key), authenticating: aad)
    }
}
