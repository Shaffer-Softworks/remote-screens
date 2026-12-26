#include "board_4b.h"
#include "panel_memory.h"
#include "panel_player.h"

#include <algorithm>
#include <atomic>
#include <cstdlib>
#include <cstdio>
#include <cstring>
#include <deque>
#include <string>
#include <tuple>
#include <utility>
#include <vector>

#include "esp_event.h"
#include "esp_heap_caps.h"
#include "esp_log.h"
#include "esp_netif.h"
#include "esp_random.h"
#include "esp_timer.h"
#include "esp_websocket_client.h"
#include "esp_wifi.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"
#include "freertos/task.h"
#include "mdns.h"
#include "nvs.h"
#include "nvs_flash.h"

namespace {

constexpr char TAG[] = "panel";
constexpr int PANEL_DENSITY_NUMERATOR = 1;
constexpr int SEARCH_TIMEOUT_MS = 3000;
constexpr int SEARCH_DELAY_MS = 2000;
constexpr int SOCKET_RECONNECT_MS = 5000;
constexpr int SOCKET_TIMEOUT_MS = 10000;
constexpr int SOCKET_STACK_BYTES = 8192;

/** Lost connections in a row before the address is looked up again. The client itself retries until then. */
constexpr int SOCKET_FAILURE_LIMIT = 3;
constexpr int SEND_TIMEOUT_MS = 2000;
constexpr int OUTBOX_SLOTS = 16;
constexpr int LINK_POLL_MS = 250;
constexpr int64_t STANDBY_POLL_MS = 60 * 1000;
constexpr int WIFI_RETRY_FIRST_MS = 1000;
constexpr int WIFI_RETRY_LONGEST_MS = 30000;
constexpr int64_t MICROSECONDS_PER_MS = 1000;
constexpr int FRAME_BYTES_PER_PIXEL = 4;
constexpr uint32_t ORDINARY_MEMORY = MALLOC_CAP_INTERNAL | MALLOC_CAP_DEFAULT;
constexpr int MESSAGE_CAP = 256 * 1024;
constexpr uint32_t INK = 0xFFFFFFFFu;
constexpr int PAIR_SCALE = 4;
#ifdef CONFIG_PANEL_DEBUG_SCREENSHOT
constexpr int SHOT_STEP = 4;
constexpr int SHOT_FALLBACK_MS = 24000;
constexpr uint32_t BYTE_MASK = 0xFFu;
#endif
constexpr int TOKEN_CAP = 64;
constexpr int MEMORY_LOG_FIRST_MS = 60 * 1000;
constexpr int MEMORY_LOG_EVERY_MS = 5 * 60 * 1000;
/** Layout takes 176 bytes for each open container, so [PANEL_NESTING] of them take 11 KB before any text is measured. */
constexpr int PAINT_STACK_BYTES = 20480;
constexpr char PAGE_TURN[] = "_|page|";
constexpr char TOKEN_KEY[] = "token";
constexpr char SERVER_ID_KEY[] = "server_id";
constexpr char PAGE_VARIABLE[] = "page";
constexpr int PAGE_UNKNOWN = -1;

using Vars = std::vector<std::tuple<std::string, std::string, std::string>>;

/** Something for the paint task to do. Other tasks only post these; they never touch [Display]. */
struct PaintEvent {
    enum class Kind {
        PAIRING,
        ADOPTED,
        DOCUMENT,
        VARS,
        TAP,
        SIGN,
        SETTINGS,
        WAKE,
        SLEEP,
#ifdef CONFIG_PANEL_DEBUG_SCREENSHOT
        SHOT,
#endif
    };

    Kind kind = Kind::VARS;
    std::string pairingCode;
    std::vector<uint8_t> bytes;
    int revision = 0;
    Vars vars;
    int x = 0;
    int y = 0;
    PanelSign sign = PanelSign::NONE;
    PanelSettings settings;
};

/** What is on the glass. Only the paint task reads or writes it. */
struct Display {
    PanelDocument document;
    uint32_t* pixels = nullptr;
    int revision = 0;
    bool ready = false;
    int page = 0;

    /** The page the add-on last heard of in this session, or [PAGE_UNKNOWN] when it chose the page itself. */
    int reportedPage = PAGE_UNKNOWN;

    /** The code on show while [ready] is false. */
    std::string pairingCode;
    PanelSign sign = PanelSign::NONE;

    /** What the sign covers now, empty when there is none. */
    PanelRect signRect;

    PanelStandby standby;
    int brightness = 100;

    /** What the add-on takes the panel for. It starts each session with awake. */
    bool reportedAwake = true;
};

/** The conversation with the add-on. Only the socket's own task uses it once that has started. */
struct Session {
    std::string incoming;
    PanelPairing pairing;

    /** A hello went out and no welcome has come back yet. */
    bool isWaiting = false;
};

Display display;
Session session;
std::string panelId;

// Fixed before any task starts.
int panelWidth = CONFIG_PANEL_WIDTH;
int panelHeight = CONFIG_PANEL_HEIGHT;

std::deque<PaintEvent> events;
SemaphoreHandle_t eventLock = nullptr;
TaskHandle_t paintHandle = nullptr;

/** Messages for the add-on, as `std::string*`. The main task sends them, so nothing else waits for the network. */
QueueHandle_t outbox = nullptr;

std::atomic<bool> wifiReady{false};
std::atomic<bool> wifiLost{false};
std::atomic<bool> socketReady{false};
std::atomic<int> socketFailures{0};
std::atomic<bool> welcomed{false};
std::atomic<int> refusals{0};

extern "C" void __attribute__((weak)) panel_present_frame(
    const uint32_t* pixels,
    int x,
    int y,
    int width,
    int height,
    int stride
) {
    (void)pixels;
    (void)x;
    (void)y;
    (void)width;
    (void)height;
    (void)stride;
}

extern "C" bool __attribute__((weak)) panel_read_touch(int* x, int* y, bool* down) {
    (void)x;
    (void)y;
    (void)down;
    return false;
}

int64_t nowMs() {
    return esp_timer_get_time() / MICROSECONDS_PER_MS;
}

void present(const PanelRect& rect) {
    int x = std::max(0, rect.x);
    int y = std::max(0, rect.y);
    int width = std::min(panelWidth - x, rect.w);
    int height = std::min(panelHeight - y, rect.h);
    if (width <= 0 || height <= 0) {
        x = 0;
        y = 0;
        width = panelWidth;
        height = panelHeight;
    }
    panel_present_frame(display.pixels, x, y, width, height, panelWidth);
}

void showPairing(const std::string& code) {
    std::fill(display.pixels, display.pixels + static_cast<size_t>(panelWidth * panelHeight), 0xFF101418u);
    std::string line = code.empty() ? "PAIR" : code;
    panelDrawText(display.pixels, panelWidth, panelHeight, panelWidth, line.c_str(), 16, panelHeight / 2, PAIR_SCALE, INK);
    display.signRect = panelDrawSign(display.pixels, panelWidth, panelHeight, display.sign);
    present(PanelRect{0, 0, panelWidth, panelHeight});
}

#ifdef CONFIG_PANEL_DEBUG_SCREENSHOT
/** Prints the first frame to the serial port, once. Nothing is painted and no tap is answered meanwhile. */
void dumpShot() {
    static bool sent = false;
    if (sent || display.pixels == nullptr || panelWidth < SHOT_STEP || panelHeight < SHOT_STEP) return;
    sent = true;
    int shotW = panelWidth / SHOT_STEP;
    int shotH = panelHeight / SHOT_STEP;
    std::vector<uint8_t> rgb(static_cast<size_t>(shotW * shotH * 3));
    size_t cursor = 0;
    for (int y = 0; y < shotH * SHOT_STEP; y += SHOT_STEP) {
        for (int x = 0; x < shotW * SHOT_STEP; x += SHOT_STEP) {
            uint32_t pixel = display.pixels[static_cast<size_t>(y) * static_cast<size_t>(panelWidth) + static_cast<size_t>(x)];
            rgb[cursor++] = static_cast<uint8_t>(pixel & BYTE_MASK);
            rgb[cursor++] = static_cast<uint8_t>((pixel >> 8) & BYTE_MASK);
            rgb[cursor++] = static_cast<uint8_t>((pixel >> 16) & BYTE_MASK);
        }
    }
    esp_log_level_set("*", ESP_LOG_NONE);
    printf("FRAME_BEGIN %d %d\n", shotW, shotH);
    fwrite(rgb.data(), 1, rgb.size(), stdout);
    printf("\nFRAME_END\n");
    fflush(stdout);
    esp_log_level_set("*", ESP_LOG_INFO);
}
#endif

void showDocument() {
    display.document.layout();
    PanelFrame frame;
    std::string font = "/fonts/Roboto-Regular.ttf";
    if (!panelPaint(&display.document, display.pixels, panelWidth, panelHeight, font.c_str(), &frame)) {
        ESP_LOGE(TAG, "paint failed");
        return;
    }
    ESP_LOGI(TAG, "document %d bytes, frame %d us, dirty %d,%d %dx%d", frame.documentBytes, frame.microseconds, frame.dirty.x, frame.dirty.y, frame.dirty.w, frame.dirty.h);
    // The page may have been painted over the sign, so it goes on top again.
    display.signRect = panelDrawSign(display.pixels, panelWidth, panelHeight, display.sign);
    present(frame.dirty);
    if (display.signRect.w > 0) present(display.signRect);
#ifdef CONFIG_PANEL_DEBUG_SCREENSHOT
    dumpShot();
#endif
}

/** Shows [sign] over the page, or takes the last one away. The page itself stays. */
void showSign(PanelSign sign) {
    if (sign == display.sign) return;
    display.sign = sign;
    if (!display.ready) {
        showPairing(display.pairingCode);
        return;
    }
    // Paints the page again under the old sign. With no old sign there is nothing to clear.
    if (display.signRect.w > 0) {
        display.document.dirty = display.signRect;
        showDocument();
        return;
    }
    display.signRect = panelDrawSign(display.pixels, panelWidth, panelHeight, sign);
    if (display.signRect.w > 0) present(display.signRect);
}

/** Saves [value] at [key], or removes the key when it is empty. */
void saveString(nvs_handle_t store, const char* key, const std::string& value) {
    if (value.empty()) {
        nvs_erase_key(store, key);
    } else {
        nvs_set_str(store, key, value.c_str());
    }
}

std::string loadString(nvs_handle_t store, const char* key) {
    char existing[TOKEN_CAP] = {};
    size_t length = sizeof(existing);
    if (nvs_get_str(store, key, existing, &length) != ESP_OK) return {};
    return existing;
}

void savePairing(const PanelPairing& pairing) {
    if (pairing.token.size() >= TOKEN_CAP || pairing.serverId.size() >= TOKEN_CAP) {
        ESP_LOGE(TAG, "pairing is too long to save");
        return;
    }
    nvs_handle_t store;
    if (nvs_open("panel", NVS_READWRITE, &store) != ESP_OK) return;
    saveString(store, TOKEN_KEY, pairing.token);
    saveString(store, SERVER_ID_KEY, pairing.serverId);
    esp_err_t result = nvs_commit(store);
    nvs_close(store);
    if (result != ESP_OK) {
        ESP_LOGE(TAG, "pairing not saved");
        return;
    }
    ESP_LOGI(TAG, "pairing %s", pairing.token.empty() ? "dropped" : "saved");
}

PanelPairing loadPairing() {
    nvs_handle_t store;
    PanelPairing pairing;
    if (nvs_open("panel", NVS_READONLY, &store) != ESP_OK) return pairing;
    pairing.token = loadString(store, TOKEN_KEY);
    pairing.serverId = loadString(store, SERVER_ID_KEY);
    nvs_close(store);
    return pairing;
}

void post(PaintEvent event) {
    xSemaphoreTake(eventLock, portMAX_DELAY);
    if (event.kind == PaintEvent::Kind::DOCUMENT) {
        // The new document carries every value, so an older one still waiting has nothing to add.
        auto stale = [](const PaintEvent& waiting) {
            return waiting.kind == PaintEvent::Kind::DOCUMENT || waiting.kind == PaintEvent::Kind::VARS;
        };
        events.erase(std::remove_if(events.begin(), events.end(), stale), events.end());
    }
    events.push_back(std::move(event));
    xSemaphoreGive(eventLock);
    if (paintHandle != nullptr) xTaskNotifyGive(paintHandle);
}

/** Hands [message] to the main task without waiting. With no connection or no room it is dropped. */
void sendLater(const std::string& message) {
    if (!socketReady) {
        ESP_LOGW(TAG, "not connected, message dropped");
        return;
    }
    auto* waiting = new std::string(message);
    if (xQueueSend(outbox, &waiting, 0) == pdTRUE) return;
    delete waiting;
    ESP_LOGW(TAG, "too many messages waiting, one dropped");
}

bool pageTurn(const std::string& action, int* page) {
    const size_t prefix = sizeof(PAGE_TURN) - 1;
    if (action.compare(0, prefix, PAGE_TURN) != 0) return false;
    *page = std::atoi(action.c_str() + prefix);
    return *page >= 0;
}

bool applyVars(const Vars& vars) {
    bool changed = false;
    for (const auto& var : vars) {
        if (!display.document.setVar(std::get<0>(var), std::get<1>(var), std::get<2>(var))) continue;
        changed = true;
        if (std::get<0>(var) == PAGE_VARIABLE) display.document.dirty = PanelRect{0, 0, panelWidth, panelHeight};
    }
    display.page = display.document.page();
    return changed;
}

bool loadDocument(const PaintEvent& event) {
    size_t internalBefore = heap_caps_get_free_size(ORDINARY_MEMORY);
    size_t psramBefore = heap_caps_get_free_size(MALLOC_CAP_SPIRAM);
    PanelDocument next;
    std::string error;
    if (!next.load(event.bytes.data(), event.bytes.size(), &error)) {
        ESP_LOGE(TAG, "document rejected: %s", error.c_str());
        return false;
    }
    ESP_LOGI(
        TAG,
        "page takes about %d bytes internal and %d PSRAM; internal %u free, %u lowest",
        static_cast<int>(internalBefore) - static_cast<int>(heap_caps_get_free_size(ORDINARY_MEMORY)),
        static_cast<int>(psramBefore) - static_cast<int>(heap_caps_get_free_size(MALLOC_CAP_SPIRAM)),
        static_cast<unsigned>(heap_caps_get_free_size(ORDINARY_MEMORY)),
        static_cast<unsigned>(heap_caps_get_minimum_free_size(ORDINARY_MEMORY))
    );
    display.document = std::move(next);
    display.revision = event.revision;
    display.ready = true;
    applyVars(event.vars);
    // Drawn before the add-on heard of the last page turn.
    if (display.reportedPage != PAGE_UNKNOWN && display.reportedPage != display.page) {
        display.reportedPage = display.page;
        sendLater(panelPage(display.page));
    }
    return true;
}

/** Runs what is under a tap. True when the frame has to be drawn again. */
bool tap(int x, int y) {
    std::string action = display.document.hit(static_cast<float>(x), static_cast<float>(y));
    if (action.empty()) return false;
    int target = 0;
    if (!pageTurn(action, &target)) {
        sendLater(panelAction(display.revision, action, display.page));
        return false;
    }
    bool changed = applyVars({{PAGE_VARIABLE, "int", std::to_string(target)}});
    display.reportedPage = display.page;
    sendLater(panelPage(display.page));
    return changed;
}

/** Sets the backlight for the moment, and tells the add-on when the panel went to standby or woke. */
void keepStandby() {
    display.standby.tick(nowMs(), !display.ready);
    int brightness = display.standby.brightness(!display.ready);
    if (brightness != display.brightness) {
        display.brightness = brightness;
        ESP_LOGI(TAG, "%s, backlight %d%%", display.standby.isAwake ? "awake" : "standby", brightness);
        board_backlight(brightness);
    }
    if (!display.ready || !socketReady || display.reportedAwake == display.standby.isAwake) return;
    display.reportedAwake = display.standby.isAwake;
    sendLater(panelState(display.reportedAwake, display.page));
}

/** How long the paint task may wait for an event before it has to look at the standby time again. */
TickType_t paintWait() {
    int64_t remaining = display.ready ? display.standby.remainingMs(nowMs()) : -1;
    if (remaining < 0) return portMAX_DELAY;
    // One tick more, so that it does not wake just before the time.
    return pdMS_TO_TICKS(std::min(remaining, STANDBY_POLL_MS)) + 1;
}

void paintTask(void* arg) {
    (void)arg;
    // Pages and drawings only: nothing here belongs to a driver.
    PanelLargeMemory large;
    while (true) {
        ulTaskNotifyTake(pdTRUE, paintWait());
        std::deque<PaintEvent> batch;
        xSemaphoreTake(eventLock, portMAX_DELAY);
        batch.swap(events);
        xSemaphoreGive(eventLock);
        bool changed = false;
        bool replaced = false;
        PanelSign sign = display.sign;
        for (const PaintEvent& event : batch) {
            switch (event.kind) {
                case PaintEvent::Kind::PAIRING:
                    display.ready = false;
                    display.pairingCode = event.pairingCode;
                    showPairing(display.pairingCode);
                    break;
                case PaintEvent::Kind::ADOPTED:
                    display.reportedPage = PAGE_UNKNOWN;
                    display.reportedAwake = true;
                    break;
                case PaintEvent::Kind::DOCUMENT:
                    if (loadDocument(event)) replaced = true;
                    break;
                case PaintEvent::Kind::VARS:
                    if (display.ready) changed = applyVars(event.vars) || changed;
                    break;
                case PaintEvent::Kind::TAP:
                    // The touch that wakes the panel presses nothing: it was dark.
                    if (display.standby.wake(nowMs())) break;
                    // Aimed at the frame on the glass, so not at a document that has not been drawn yet.
                    if (display.ready && !replaced) changed = tap(event.x, event.y) || changed;
                    break;
                case PaintEvent::Kind::SIGN:
                    sign = event.sign;
                    break;
                case PaintEvent::Kind::SETTINGS:
                    display.standby.apply(event.settings, nowMs());
                    break;
                case PaintEvent::Kind::WAKE:
                    display.standby.wake(nowMs());
                    break;
                case PaintEvent::Kind::SLEEP:
                    display.standby.sleep();
                    break;
#ifdef CONFIG_PANEL_DEBUG_SCREENSHOT
                case PaintEvent::Kind::SHOT:
                    dumpShot();
                    break;
#endif
            }
        }
        if (display.ready && (replaced || changed)) showDocument();
        showSign(sign);
        keepStandby();
    }
}

void onMessage(const std::string& json) {
    std::string type;
    std::string pairingCode;
    std::string slot;
    int revision = 0;
    std::string encoded;
    std::string token;
    std::string serverId;
    Vars vars;
    bool taken = false;
    {
        // Ends before the pairing is saved, so the settings store keeps its own memory.
        PanelLargeMemory large;
        taken = panelTakeMessage(json, &type, &pairingCode, &slot, &revision, &encoded, &vars, &token, &serverId);
    }
    if (!taken) return;
    PaintEvent event;
    if (type == "welcome") {
        session.isWaiting = false;
        refusals = 0;
        welcomed = true;
        if (session.pairing.welcome(token, pairingCode, serverId)) savePairing(session.pairing);
        event.kind = pairingCode.empty() ? PaintEvent::Kind::ADOPTED : PaintEvent::Kind::PAIRING;
        event.pairingCode = pairingCode;
        post(std::move(event));
        return;
    }
    if (type == "document" && slot == "main") {
        PanelLargeMemory large;
        if (!panelDecodeBase64(encoded, &event.bytes)) {
            ESP_LOGE(TAG, "document rejected: bad encoding");
            return;
        }
        event.kind = PaintEvent::Kind::DOCUMENT;
        event.revision = revision;
        event.vars = std::move(vars);
        post(std::move(event));
        return;
    }
    if (type == "vars") {
        event.kind = PaintEvent::Kind::VARS;
        event.vars = std::move(vars);
        post(std::move(event));
        return;
    }
    if (type == "settings" && panelTakeSettings(json, &event.settings)) {
        event.kind = PaintEvent::Kind::SETTINGS;
        post(std::move(event));
        return;
    }
    bool awake = true;
    if (type == "identify" || (type == "wake" && panelTakeWake(json, &awake))) {
        event.kind = awake ? PaintEvent::Kind::WAKE : PaintEvent::Kind::SLEEP;
        post(std::move(event));
    }
}

/** Runs on the socket's own task. Destroying a client waits for that task, so its handle holds here. */
void websocketEvent(void* arg, esp_event_base_t base, int32_t id, void* data) {
    (void)arg;
    (void)base;
    auto* event = static_cast<esp_websocket_event_data_t*>(data);
    if (id == WEBSOCKET_EVENT_CONNECTED && event != nullptr) {
        std::string hello = panelHello(
            panelId,
            "Panel",
            panelWidth,
            panelHeight,
            PANEL_DENSITY_NUMERATOR,
            session.pairing.token
        );
        ESP_LOGI(TAG, "hello token %s", session.pairing.token.empty() ? "absent" : "present");
        int sent = esp_websocket_client_send_text(event->client, hello.c_str(), static_cast<int>(hello.size()), pdMS_TO_TICKS(SOCKET_TIMEOUT_MS));
        if (sent < 0) return;
        session.isWaiting = true;
        socketFailures = 0;
        socketReady = true;
        return;
    }
    if (id == WEBSOCKET_EVENT_DISCONNECTED || id == WEBSOCKET_EVENT_CLOSED) {
        socketReady = false;
        welcomed = false;
        socketFailures++;
        // An add-on that refuses the token sends a close frame and no welcome. A connection that just breaks has no code.
        bool isRefused = session.isWaiting && event != nullptr && event->close_status_code != 0;
        refusals = isRefused ? refusals + 1 : 0;
        session.isWaiting = false;
        if (isRefused) ESP_LOGW(TAG, "the add-on refused this panel's pairing");
        return;
    }
    if (id == WEBSOCKET_EVENT_FINISH) {
        // The client gave up, so nothing will retry with it.
        socketReady = false;
        welcomed = false;
        socketFailures = SOCKET_FAILURE_LIMIT;
        return;
    }
    if (id != WEBSOCKET_EVENT_DATA || event == nullptr || event->op_code != 0x1) return;
    if (event->payload_offset == 0) session.incoming.clear();
    {
        PanelLargeMemory large;
        session.incoming.append(event->data_ptr, static_cast<size_t>(event->data_len));
    }
    if (event->payload_offset + event->data_len >= event->payload_len) {
        onMessage(session.incoming);
        session.incoming.clear();
    }
}

std::string deviceId() {
    nvs_handle_t store;
    char existing[33] = {};
    size_t length = sizeof(existing);
    if (nvs_open("panel", NVS_READWRITE, &store) != ESP_OK) return "panel";
    if (nvs_get_str(store, "device_id", existing, &length) == ESP_OK && existing[0] != '\0') {
        nvs_close(store);
        return existing;
    }
    char created[17];
    for (int index = 0; index < 16; index++) {
        created[index] = "0123456789abcdef"[esp_random() % 16];
    }
    created[16] = '\0';
    nvs_set_str(store, "device_id", created);
    nvs_commit(store);
    nvs_close(store);
    return created;
}

std::string configuredServer() {
    if (CONFIG_PANEL_SERVER[0] == '\0') return {};
    return std::string("ws://") + CONFIG_PANEL_SERVER + "/player";
}

bool discover(std::string* uri) {
    mdns_result_t* results = nullptr;
    if (mdns_query_ptr("_remotescreens", "_tcp", SEARCH_TIMEOUT_MS, 4, &results) != ESP_OK || results == nullptr) {
        return false;
    }
    bool found = false;
    for (mdns_result_t* result = results; result != nullptr && !found; result = result->next) {
        if (result->addr == nullptr) continue;
        char host[16];
        snprintf(host, sizeof(host), IPSTR, IP2STR(&result->addr->addr.u_addr.ip4));
        *uri = std::string("ws://") + host + ":" + std::to_string(result->port) + "/player";
        found = true;
    }
    mdns_query_results_free(results);
    return found;
}

esp_websocket_client_handle_t openSocket(const std::string& uri) {
    esp_websocket_client_config_t config = {};
    config.uri = uri.c_str();
    config.buffer_size = MESSAGE_CAP;
    config.task_stack = SOCKET_STACK_BYTES;
    config.reconnect_timeout_ms = SOCKET_RECONNECT_MS;
    config.network_timeout_ms = SOCKET_TIMEOUT_MS;
    config.enable_close_reconnect = true;
    esp_websocket_client_handle_t socket = esp_websocket_client_init(&config);
    if (socket == nullptr) return nullptr;
    socketFailures = 0;
    esp_websocket_register_events(socket, WEBSOCKET_EVENT_ANY, websocketEvent, nullptr);
    if (esp_websocket_client_start(socket) == ESP_OK) return socket;
    esp_websocket_client_destroy(socket);
    return nullptr;
}

void touchTask(void* arg) {
    (void)arg;
    bool wasDown = false;
    while (true) {
        int x = 0;
        int y = 0;
        bool down = false;
        if (panel_read_touch(&x, &y, &down) && down && !wasDown) {
            PaintEvent event;
            event.kind = PaintEvent::Kind::TAP;
            event.x = x;
            event.y = y;
            post(std::move(event));
        }
        wasDown = down;
        vTaskDelay(pdMS_TO_TICKS(30));
    }
}

void networkEvent(void* arg, esp_event_base_t base, int32_t id, void* data) {
    (void)arg;
    (void)data;
    if (base == WIFI_EVENT && id == WIFI_EVENT_STA_DISCONNECTED) {
        wifiReady = false;
        wifiLost = true;
    } else if (base == IP_EVENT && id == IP_EVENT_STA_GOT_IP) {
        wifiReady = true;
    }
}

/** Joins the network again after a loss, waiting twice as long after each attempt that fails. */
void keepWifi() {
    static int delayMs = WIFI_RETRY_FIRST_MS;
    static int64_t retryAt = 0;
    if (wifiReady) {
        delayMs = WIFI_RETRY_FIRST_MS;
        retryAt = 0;
        return;
    }
    if (!wifiLost) return;
    if (retryAt == 0) {
        ESP_LOGW(TAG, "Wi-Fi lost, trying again in %d ms", delayMs);
        retryAt = nowMs() + delayMs;
        delayMs = std::min(delayMs * 2, WIFI_RETRY_LONGEST_MS);
    }
    if (nowMs() < retryAt) return;
    retryAt = 0;
    wifiLost = false;
    if (esp_wifi_connect() != ESP_OK) wifiLost = true;
}

/** Opens the socket, and replaces it only once its own retries have failed. Only the main task calls this. */
void keepSocket(esp_websocket_client_handle_t* socket) {
    static int64_t searchAt = 0;
    if (!wifiReady) return;
    if (*socket != nullptr && socketFailures >= SOCKET_FAILURE_LIMIT) {
        ESP_LOGW(TAG, "server lost, looking for it again");
        esp_websocket_client_destroy(*socket);
        *socket = nullptr;
        socketReady = false;
        welcomed = false;
    }
    if (*socket != nullptr || nowMs() < searchAt) return;
    std::string uri = configuredServer();
    if (uri.empty()) discover(&uri);
    if (!uri.empty()) {
        ESP_LOGI(TAG, "server %s", uri.c_str());
        *socket = openSocket(uri);
    }
    searchAt = nowMs() + SEARCH_DELAY_MS;
}

/** Tells the paint task when the sign about the connection has to change. */
void keepSign() {
    static PanelLink link;
    static PanelSign shown = PanelSign::NONE;
    PanelSign sign = link.sign(nowMs(), wifiReady, welcomed, refusals);
    if (sign == shown) return;
    shown = sign;
    PaintEvent event;
    event.kind = PaintEvent::Kind::SIGN;
    event.sign = sign;
    post(std::move(event));
}

/**
 * Logs memory at start, once the first page is up, and then every few minutes. The 32 KB that only drivers may use
 * are left out of the internal numbers.
 */
void logMemory() {
    static int64_t nextAt = 0;
    if (nowMs() < nextAt) return;
    nextAt = nowMs() + (nextAt == 0 ? MEMORY_LOG_FIRST_MS : MEMORY_LOG_EVERY_MS);
    ESP_LOGI(
        TAG,
        "memory: internal %u free, %u lowest, %u largest block; PSRAM %u free, %u lowest; paint stack %u of %d never used",
        static_cast<unsigned>(heap_caps_get_free_size(ORDINARY_MEMORY)),
        static_cast<unsigned>(heap_caps_get_minimum_free_size(ORDINARY_MEMORY)),
        static_cast<unsigned>(heap_caps_get_largest_free_block(ORDINARY_MEMORY)),
        static_cast<unsigned>(heap_caps_get_free_size(MALLOC_CAP_SPIRAM)),
        static_cast<unsigned>(heap_caps_get_minimum_free_size(MALLOC_CAP_SPIRAM)),
        static_cast<unsigned>(uxTaskGetStackHighWaterMark(paintHandle)),
        PAINT_STACK_BYTES
    );
}

/** Sends one waiting message, or returns after a short wait for one. */
void sendNext(esp_websocket_client_handle_t socket) {
    std::string* waiting = nullptr;
    if (xQueueReceive(outbox, &waiting, pdMS_TO_TICKS(LINK_POLL_MS)) != pdTRUE) return;
    if (socket != nullptr && socketReady) {
        int sent = esp_websocket_client_send_text(socket, waiting->c_str(), static_cast<int>(waiting->size()), pdMS_TO_TICKS(SEND_TIMEOUT_MS));
        if (sent < 0) ESP_LOGW(TAG, "message not sent");
    }
    delete waiting;
}

}  // namespace

extern "C" void app_main(void) {
    esp_err_t nvs = nvs_flash_init();
    if (nvs == ESP_ERR_NVS_NO_FREE_PAGES || nvs == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        nvs_flash_erase();
        nvs_flash_init();
    }
    board_bringup();
    if (panelWidth > BOARD_WIDTH || panelHeight > BOARD_HEIGHT) {
        ESP_LOGW(TAG, "%dx%d is larger than the display, using %dx%d", panelWidth, panelHeight, BOARD_WIDTH, BOARD_HEIGHT);
    }
    panelWidth = std::min(panelWidth, BOARD_WIDTH);
    panelHeight = std::min(panelHeight, BOARD_HEIGHT);
    panelId = deviceId();
    session.pairing = loadPairing();
    size_t pixels = static_cast<size_t>(panelWidth) * static_cast<size_t>(panelHeight);
    display.pixels = static_cast<uint32_t*>(heap_caps_malloc(pixels * FRAME_BYTES_PER_PIXEL, MALLOC_CAP_SPIRAM | MALLOC_CAP_8BIT));
    if (display.pixels == nullptr) {
        display.pixels = static_cast<uint32_t*>(heap_caps_malloc(pixels * FRAME_BYTES_PER_PIXEL, MALLOC_CAP_8BIT));
    }
    if (display.pixels == nullptr) {
        ESP_LOGE(TAG, "no framebuffer");
        return;
    }
    extern const uint8_t font_start[] asm("_binary_Roboto_Regular_ttf_start");
    extern const uint8_t font_end[] asm("_binary_Roboto_Regular_ttf_end");
    panelSetFont(font_start, static_cast<size_t>(font_end - font_start));
    eventLock = xSemaphoreCreateMutex();
    outbox = xQueueCreate(OUTBOX_SLOTS, sizeof(std::string*));
    if (eventLock == nullptr || outbox == nullptr ||
        xTaskCreate(paintTask, "paint", PAINT_STACK_BYTES, nullptr, 4, &paintHandle) != pdPASS) {
        ESP_LOGE(TAG, "no memory for the paint task");
        return;
    }
    PaintEvent start;
    start.kind = PaintEvent::Kind::PAIRING;
    post(std::move(start));
    esp_netif_init();
    esp_event_loop_create_default();
    esp_netif_create_default_wifi_sta();
    esp_event_handler_register(WIFI_EVENT, WIFI_EVENT_STA_DISCONNECTED, networkEvent, nullptr);
    esp_event_handler_register(IP_EVENT, IP_EVENT_STA_GOT_IP, networkEvent, nullptr);
    wifi_init_config_t wifi = WIFI_INIT_CONFIG_DEFAULT();
    esp_wifi_init(&wifi);
    esp_wifi_set_mode(WIFI_MODE_STA);
    wifi_config_t station = {};
    std::strncpy(reinterpret_cast<char*>(station.sta.ssid), CONFIG_PANEL_WIFI_SSID, sizeof(station.sta.ssid) - 1);
    std::strncpy(reinterpret_cast<char*>(station.sta.password), CONFIG_PANEL_WIFI_PASSWORD, sizeof(station.sta.password) - 1);
    esp_wifi_set_config(WIFI_IF_STA, &station);
    esp_wifi_start();
    if (esp_wifi_connect() != ESP_OK) wifiLost = true;
    mdns_init();
    xTaskCreate(touchTask, "touch", 4096, nullptr, 4, nullptr);
    esp_websocket_client_handle_t socket = nullptr;
#ifdef CONFIG_PANEL_DEBUG_SCREENSHOT
    bool shotAsked = false;
#endif
    while (true) {
        sendNext(socket);
        keepWifi();
        keepSocket(&socket);
        keepSign();
        logMemory();
#ifdef CONFIG_PANEL_DEBUG_SCREENSHOT
        if (!shotAsked && nowMs() >= SHOT_FALLBACK_MS) {
            shotAsked = true;
            PaintEvent shot;
            shot.kind = PaintEvent::Kind::SHOT;
            post(std::move(shot));
        }
#endif
    }
}
