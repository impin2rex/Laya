import CryptoKit
import Foundation
import LayaKit

/// Laya Connect's P-256 and AES-GCM for the Kotlin side (ConnectPrimitives on iOS): CryptoKit has no
/// C or Objective-C API, so Kotlin reaches it through this. Byte for byte what java.security does on
/// Android and the desktop; ConnectCryptoTest's vector (scripts/connect_vector.py) is the check.
final class ConnectCryptoNativeImpl: NSObject, ConnectCryptoNative {
    func generateKeyPair() -> [Data] {
        let key = P256.KeyAgreement.PrivateKey()
        return [key.rawRepresentation, key.publicKey.x963Representation]
    }

    func agree(privateKey: Data, peerPublic: Data) -> Data? {
        guard let own = try? P256.KeyAgreement.PrivateKey(rawRepresentation: privateKey),
              let peer = try? P256.KeyAgreement.PublicKey(x963Representation: peerPublic),
              let secret = try? own.sharedSecretFromKeyAgreement(with: peer) else { return nil }
        // The raw shared X coordinate, as java.security's ECDH answers: no KDF here, HKDF runs in Kotlin.
        return secret.withUnsafeBytes { Data($0) }
    }

    func seal(key: Data, nonce: Data, plain: Data) -> Data? {
        guard let iv = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.seal(plain, using: SymmetricKey(data: key), nonce: iv) else { return nil }
        return box.ciphertext + box.tag
    }

    func open(key: Data, nonce: Data, sealed: Data) -> Data? {
        guard sealed.count >= 16, let iv = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.SealedBox(nonce: iv, ciphertext: sealed.dropLast(16), tag: sealed.suffix(16)) else { return nil }
        return try? AES.GCM.open(box, using: SymmetricKey(data: key))
    }
}
