#pragma once

#include <mbedtls/gcm.h>

#include <functional>
#include <string>

#include "mirror_protocol.h"

/**
 * Keeps a panel and its bridge private: how they agree on a key the first time, and how each message is sealed after
 * that. The cryptography is mbedTLS's; this only puts it in order.
 *
 * Pairing is a Diffie-Hellman exchange whose result both sides turn into the same six digits. Somebody in between
 * would have two exchanges and so two codes. The board first sends a hash of its half (COMMIT), so nobody can try
 * halves until the codes agree: one guess in a million for each attempt.
 */
namespace mirror {

using Random = std::function<void(uint8_t* bytes, size_t size)>;
using PublicKey = std::array<uint8_t, KEY_BYTES>;

/** Seals the messages of one direction of one connection, or opens them. AES-256-GCM. */
class Cipher {
public:
    Cipher();
    ~Cipher();
    Cipher(const Cipher&) = delete;
    Cipher& operator=(const Cipher&) = delete;

    /** Starts to count at zero again, so a [key] may be used for one connection only. */
    bool begin(const Key& key);

    /** Encrypts [size] bytes where they are, and writes [SEAL_BYTES] of proof after them. */
    bool seal(const uint8_t* header, uint8_t* bytes, size_t size);

    /** Undoes [seal]. False when anything was changed, left out, repeated or sent in another order. */
    bool open(const uint8_t* header, uint8_t* bytes, size_t size);

private:
    bool nextNonce(uint8_t* nonce);

    mbedtls_gcm_context context;
    uint64_t count = 0;
    bool hasKey = false;
};

struct SessionKeys {
    Key toBoard;
    Key toBridge;
};

/** New keys for each connection, as both nonces are new. */
SessionKeys sessionKeys(const Key& key, const Hello& hello, const Nonce& bridgeNonce);

/** One attempt to agree on a key. The board and the bridge each have one. */
class KeyExchange {
public:
    KeyExchange() = default;
    ~KeyExchange();
    KeyExchange(const KeyExchange&) = delete;
    KeyExchange& operator=(const KeyExchange&) = delete;

    /** Makes a key pair for this attempt. */
    bool begin(const Random& random);
    const PublicKey& ours() const { return publicKey; }

    /** What the board sends first, for its own key and [salt]. */
    static Mac commitment(const PublicKey& boardKey, const Key& salt);

    /** Works out the rest. False when the other side's key is not a usable one. */
    bool finish(const Hello& hello, const PublicKey& boardKey, const PublicKey& bridgeKey, const Key& salt, bool isBoard, const Random& random);

    /** After [finish]: the six digits, the key to keep, and each side's proof that it has it. */
    std::string code;
    Key key{};
    Mac bridgeConfirm{};
    Mac boardConfirm{};

private:
    Key privateKey{};
    PublicKey publicKey{};
};

/** Overwrites a secret in a way that the compiler does not leave out. */
void wipe(void* bytes, size_t size);

/** Whether there is a key at all. All zeros stands for none. */
bool isKey(const Key& key);

std::string writeKey(const Key& key);

}  // namespace mirror
