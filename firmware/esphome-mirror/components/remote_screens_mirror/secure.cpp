#include "secure.h"

#include <mbedtls/ecdh.h>
#include <mbedtls/ecp.h>
#include <mbedtls/platform_util.h>

#include <cstdio>
#include <cstring>

namespace mirror {

namespace {

constexpr unsigned KEY_BITS = KEY_BYTES * 8;
constexpr size_t GCM_NONCE_BYTES = 12;
constexpr uint32_t CODE_LIMIT = 1000000;
constexpr char PURPOSE[] = "Remote Screens pairing 1";

/** Puts what both sides have to agree on in one row. */
template <size_t Capacity>
struct Row {
    uint8_t bytes[Capacity];
    size_t size = 0;

    void add(const void* part, size_t length) {
        std::memcpy(bytes + size, part, length);
        size += length;
    }
};

Mac derive(const Key& key, const char* purpose) {
    return hmac(key, reinterpret_cast<const uint8_t*>(purpose), std::strlen(purpose));
}

int giveRandom(void* random, unsigned char* bytes, size_t size) {
    (*static_cast<const Random*>(random))(bytes, size);
    return 0;
}

/** Curve25519 and the numbers on it, freed together. */
struct Curve {
    Curve() {
        mbedtls_ecp_group_init(&group);
        mbedtls_ecp_point_init(&point);
        mbedtls_mpi_init(&secret);
        mbedtls_mpi_init(&shared);
        isReady = mbedtls_ecp_group_load(&group, MBEDTLS_ECP_DP_CURVE25519) == 0;
    }
    ~Curve() {
        mbedtls_mpi_free(&shared);
        mbedtls_mpi_free(&secret);
        mbedtls_ecp_point_free(&point);
        mbedtls_ecp_group_free(&group);
    }
    mbedtls_ecp_group group;
    mbedtls_ecp_point point;
    mbedtls_mpi secret;
    mbedtls_mpi shared;
    bool isReady = false;
};

}  // namespace

void wipe(void* bytes, size_t size) {
    mbedtls_platform_zeroize(bytes, size);
}

bool isKey(const Key& key) {
    uint8_t any = 0;
    for (uint8_t part : key) any |= part;
    return any != 0;
}

std::string writeKey(const Key& key) {
    std::string text;
    for (uint8_t part : key) {
        text += "0123456789abcdef"[part >> 4];
        text += "0123456789abcdef"[part & 15];
    }
    return text;
}

Cipher::Cipher() {
    mbedtls_gcm_init(&context);
}

Cipher::~Cipher() {
    mbedtls_gcm_free(&context);
}

bool Cipher::begin(const Key& key) {
    mbedtls_gcm_free(&context);
    mbedtls_gcm_init(&context);
    count = 0;
    hasKey = mbedtls_gcm_setkey(&context, MBEDTLS_CIPHER_ID_AES, key.data(), KEY_BITS) == 0;
    return hasKey;
}

bool Cipher::nextNonce(uint8_t* nonce) {
    if (!hasKey || count == UINT64_MAX) return false;
    std::memset(nonce, 0, GCM_NONCE_BYTES);
    for (size_t index = 0; index < sizeof(count); index++) nonce[GCM_NONCE_BYTES - 1 - index] = static_cast<uint8_t>(count >> (8 * index));
    count++;
    return true;
}

bool Cipher::seal(const uint8_t* header, uint8_t* bytes, size_t size) {
    uint8_t nonce[GCM_NONCE_BYTES];
    if (!nextNonce(nonce)) return false;
    return mbedtls_gcm_crypt_and_tag(
               &context, MBEDTLS_GCM_ENCRYPT, size, nonce, sizeof(nonce), header, HEADER_BYTES, bytes, bytes, SEAL_BYTES, bytes + size
           ) == 0;
}

bool Cipher::open(const uint8_t* header, uint8_t* bytes, size_t size) {
    uint8_t nonce[GCM_NONCE_BYTES];
    if (!nextNonce(nonce)) return false;
    bool isRight = mbedtls_gcm_auth_decrypt(
                       &context, size, nonce, sizeof(nonce), header, HEADER_BYTES, bytes + size, SEAL_BYTES, bytes, bytes
                   ) == 0;
    // After a wrong message nothing of this connection is believed any more.
    if (!isRight) hasKey = false;
    return isRight;
}

SessionKeys sessionKeys(const Key& key, const Hello& hello, const Nonce& bridgeNonce) {
    auto keyFor = [&](const char* direction) {
        Row<16 + Hello::FULL_BYTES + NONCE_BYTES> row;
        uint8_t said[Hello::FULL_BYTES];
        putHello(said, hello);
        row.add(direction, std::strlen(direction));
        row.add(said, hello.size());
        row.add(bridgeNonce.data(), bridgeNonce.size());
        return hmac(key, row.bytes, row.size);
    };
    return {keyFor("to the board"), keyFor("to the bridge")};
}

KeyExchange::~KeyExchange() {
    wipe(privateKey.data(), privateKey.size());
    wipe(key.data(), key.size());
}

bool KeyExchange::begin(const Random& random) {
    Curve curve;
    auto* source = const_cast<Random*>(&random);
    size_t size = 0;
    return curve.isReady && mbedtls_ecp_gen_keypair(&curve.group, &curve.secret, &curve.point, giveRandom, source) == 0 &&
        mbedtls_mpi_write_binary_le(&curve.secret, privateKey.data(), privateKey.size()) == 0 &&
        mbedtls_ecp_point_write_binary(
            &curve.group, &curve.point, MBEDTLS_ECP_PF_UNCOMPRESSED, &size, publicKey.data(), publicKey.size()
        ) == 0 &&
        size == publicKey.size();
}

Mac KeyExchange::commitment(const PublicKey& boardKey, const Key& salt) {
    return hmac(salt, boardKey.data(), boardKey.size());
}

bool KeyExchange::finish(
    const Hello& hello, const PublicKey& boardKey, const PublicKey& bridgeKey, const Key& salt, bool isBoard, const Random& random
) {
    const PublicKey& theirs = isBoard ? bridgeKey : boardKey;
    Curve curve;
    Key secret{};
    bool isDone = curve.isReady && mbedtls_mpi_read_binary_le(&curve.secret, privateKey.data(), privateKey.size()) == 0 &&
        mbedtls_ecp_point_read_binary(&curve.group, &curve.point, theirs.data(), theirs.size()) == 0 &&
        mbedtls_ecp_check_pubkey(&curve.group, &curve.point) == 0 &&
        mbedtls_ecdh_compute_shared(
            &curve.group, &curve.shared, &curve.point, &curve.secret, giveRandom, const_cast<Random*>(&random)
        ) == 0 &&
        mbedtls_mpi_write_binary_le(&curve.shared, secret.data(), secret.size()) == 0 && isKey(secret);
    wipe(privateKey.data(), privateKey.size());
    if (!isDone) return false;
    // Everything that was said goes in, so a change to any of it gives other codes.
    Row<sizeof(PURPOSE) + Hello::FULL_BYTES + 3 * KEY_BYTES> row;
    uint8_t said[Hello::FULL_BYTES];
    putHello(said, hello);
    row.add(PURPOSE, sizeof(PURPOSE));
    row.add(said, hello.size());
    row.add(boardKey.data(), boardKey.size());
    row.add(bridgeKey.data(), bridgeKey.size());
    row.add(salt.data(), salt.size());
    Key master = hmac(secret, row.bytes, row.size);
    key = derive(master, "key");
    bridgeConfirm = derive(master, "bridge");
    boardConfirm = derive(master, "board");
    Mac digits = derive(master, "code");
    uint64_t number = 0;
    for (size_t index = 0; index < sizeof(number); index++) number = number << 8 | digits[index];
    char text[8];
    std::snprintf(text, sizeof(text), "%06u", static_cast<unsigned>(number % CODE_LIMIT));
    code = text;
    wipe(secret.data(), secret.size());
    wipe(master.data(), master.size());
    return true;
}

}  // namespace mirror
