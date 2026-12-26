#include <algorithm>
#include <atomic>
#include <cstring>

#include "board_loop.h"
#include "esp_event.h"
#include "esp_heap_caps.h"
#include "esp_log.h"
#include "esp_netif.h"
#include "esp_timer.h"
#include "esp_wifi.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs_flash.h"
#include "sunton_35.h"

namespace {

constexpr char TAG[] = "mirror";
constexpr int LOOP_WAIT_MS = 10;
constexpr int LOOP_STACK_BYTES = 6144;
constexpr int64_t US_PER_MS = 1000;
constexpr int WIFI_RETRY_FIRST_MS = 1000;
constexpr int WIFI_RETRY_LONGEST_MS = 30000;
constexpr int KEEP_EVERY_MS = 250;
constexpr int64_t MEMORY_LOG_EVERY_MS = 60 * 1000;

Sunton35 board;
std::atomic<bool> isOnline{false};
std::atomic<bool> isWifiLost{false};
TaskHandle_t loopTask = nullptr;

int64_t nowMs() {
    return esp_timer_get_time() / US_PER_MS;
}

void networkEvent(void* arg, esp_event_base_t base, int32_t id, void* data) {
    (void)arg;
    (void)data;
    if (base == WIFI_EVENT && id == WIFI_EVENT_STA_DISCONNECTED) {
        isOnline = false;
        isWifiLost = true;
    } else if (base == IP_EVENT && id == IP_EVENT_STA_GOT_IP) {
        isOnline = true;
        ESP_LOGI(TAG, "online at %s, port %d", board.address().c_str(), CONFIG_MIRROR_PORT);
    }
}

/** Joins the network again after a loss, waiting twice as long after each attempt that fails. */
void keepWifi() {
    static int delayMs = WIFI_RETRY_FIRST_MS;
    static int64_t retryAt = 0;
    if (isOnline) {
        delayMs = WIFI_RETRY_FIRST_MS;
        retryAt = 0;
        return;
    }
    if (!isWifiLost) return;
    if (retryAt == 0) {
        ESP_LOGW(TAG, "Wi-Fi lost, trying again in %d ms", delayMs);
        retryAt = nowMs() + delayMs;
        delayMs = std::min(delayMs * 2, WIFI_RETRY_LONGEST_MS);
    }
    if (nowMs() < retryAt) return;
    retryAt = 0;
    isWifiLost = false;
    if (esp_wifi_connect() != ESP_OK) isWifiLost = true;
}

void beginWifi() {
    ESP_ERROR_CHECK(esp_netif_init());
    ESP_ERROR_CHECK(esp_event_loop_create_default());
    esp_netif_create_default_wifi_sta();
    esp_event_handler_register(WIFI_EVENT, WIFI_EVENT_STA_DISCONNECTED, networkEvent, nullptr);
    esp_event_handler_register(IP_EVENT, IP_EVENT_STA_GOT_IP, networkEvent, nullptr);
    wifi_init_config_t wifi = WIFI_INIT_CONFIG_DEFAULT();
    ESP_ERROR_CHECK(esp_wifi_init(&wifi));
    ESP_ERROR_CHECK(esp_wifi_set_storage(WIFI_STORAGE_RAM));
    ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_STA));
    wifi_config_t station = {};
    std::strncpy(reinterpret_cast<char*>(station.sta.ssid), CONFIG_MIRROR_WIFI_SSID, sizeof(station.sta.ssid));
    std::strncpy(reinterpret_cast<char*>(station.sta.password), CONFIG_MIRROR_WIFI_PASSWORD, sizeof(station.sta.password));
    ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_STA, &station));
    ESP_ERROR_CHECK(esp_wifi_start());
    // The radio stays awake, so that a touch and its answer do not wait for the next beacon.
    esp_wifi_set_ps(WIFI_PS_NONE);
    if (esp_wifi_connect() != ESP_OK) isWifiLost = true;
}

void logMemory() {
    static int64_t nextAt = 0;
    if (nowMs() < nextAt) return;
    nextAt = nowMs() + MEMORY_LOG_EVERY_MS;
    int strength = 0;
    if (isOnline) esp_wifi_sta_get_rssi(&strength);
    ESP_LOGI(
        TAG,
        "memory: %u free, %u lowest, %u largest block; loop stack %u of %d never used; Wi-Fi %d dBm",
        static_cast<unsigned>(heap_caps_get_free_size(MALLOC_CAP_8BIT)),
        static_cast<unsigned>(heap_caps_get_minimum_free_size(MALLOC_CAP_8BIT)),
        static_cast<unsigned>(heap_caps_get_largest_free_block(MALLOC_CAP_8BIT)),
        static_cast<unsigned>(uxTaskGetStackHighWaterMark(loopTask)),
        LOOP_STACK_BYTES,
        strength
    );
}

void runLoop(void* loop) {
    while (true) static_cast<BoardLoop*>(loop)->step(LOOP_WAIT_MS);
}

}  // namespace

extern "C" void app_main(void) {
    esp_err_t store = nvs_flash_init();
    if (store == ESP_ERR_NVS_NO_FREE_PAGES || store == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_ERROR_CHECK(nvs_flash_erase());
        store = nvs_flash_init();
    }
    ESP_ERROR_CHECK(store);
    if (!board.begin()) {
        ESP_LOGE(TAG, "the glass did not start");
        return;
    }
    mirror::Key key;
    if (!mirror::readKey(CONFIG_MIRROR_KEY, &key)) {
        // Without a key anybody could draw, so the port stays closed.
        ESP_LOGE(TAG, "MIRROR_KEY has to be 64 hexadecimal digits");
        return;
    }
    beginWifi();
    static BoardLoop loop(&board, key, Sunton35::WIDTH, Sunton35::HEIGHT);
    if (!loop.listenOn(CONFIG_MIRROR_PORT) || xTaskCreate(runLoop, "loop", LOOP_STACK_BYTES, &loop, 5, &loopTask) != pdPASS) {
        ESP_LOGE(TAG, "the port did not open");
        return;
    }
    while (true) {
        keepWifi();
        logMemory();
        vTaskDelay(pdMS_TO_TICKS(KEEP_EVERY_MS));
    }
}
