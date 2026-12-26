#include "sunton_35.h"

#include <algorithm>

#include "driver/gpio.h"
#include "driver/ledc.h"
#include "driver/spi_master.h"
#include "esp_heap_caps.h"
#include "esp_log.h"
#include "esp_netif.h"
#include "esp_random.h"
#include "esp_timer.h"
#include "freertos/task.h"
#include "sdkconfig.h"

namespace {

constexpr char TAG[] = "mirror";

// The board also has an RGB light on GPIO 4, 16 and 17. This program leaves those pins alone.
constexpr gpio_num_t PIN_CLOCK = GPIO_NUM_14;
constexpr gpio_num_t PIN_DATA = GPIO_NUM_13;
constexpr gpio_num_t PIN_SELECT = GPIO_NUM_15;
constexpr gpio_num_t PIN_COMMAND = GPIO_NUM_2;
constexpr gpio_num_t PIN_LIGHT = GPIO_NUM_27;
constexpr gpio_num_t PIN_TOUCH_DATA = GPIO_NUM_33;
constexpr gpio_num_t PIN_TOUCH_CLOCK = GPIO_NUM_32;
constexpr gpio_num_t PIN_TOUCH_RESET = GPIO_NUM_25;

constexpr int GLASS_HZ = 40 * 1000 * 1000;
constexpr int GLASS_QUEUE = 2;
constexpr int BUFFERS = 2;

constexpr ledc_channel_t LIGHT_CHANNEL = LEDC_CHANNEL_0;
constexpr ledc_timer_t LIGHT_TIMER = LEDC_TIMER_0;
constexpr int LIGHT_HZ = 5000;
constexpr int LIGHT_FULL = 1023;
constexpr int PERCENT = 100;

constexpr uint8_t TOUCH_ADDRESSES[] = {0x5D, 0x14};
constexpr int TOUCH_HZ = 400 * 1000;
constexpr int TOUCH_EVERY_MS = 10;
constexpr int TOUCH_TIMEOUT_MS = 20;
constexpr int TOUCH_RESET_MS = 10;
constexpr int TOUCH_START_MS = 60;
constexpr int TOUCH_STACK_BYTES = 3072;
constexpr int TOUCHES_WAITING = 16;
constexpr uint8_t TOUCH_STATE[] = {0x81, 0x4E};
constexpr uint8_t TOUCH_CLEAR[] = {0x81, 0x4E, 0x00};
constexpr uint8_t TOUCH_READY = 0x80;
constexpr uint8_t TOUCH_COUNT = 0x07;

constexpr uint8_t SET_COLUMNS = 0x2A;
constexpr uint8_t SET_ROWS = 0x2B;
constexpr uint8_t WRITE_PIXELS = 0x2C;

/** Memory order: from right to left, blue before red. Upside down is the same with both directions turned. */
#ifdef CONFIG_MIRROR_UPSIDE_DOWN
constexpr uint8_t ORDER = 0x88;
constexpr bool IS_UPSIDE_DOWN = true;
#else
constexpr uint8_t ORDER = 0x48;
constexpr bool IS_UPSIDE_DOWN = false;
#endif
#ifdef CONFIG_MIRROR_INVERT_COLORS
constexpr uint8_t INVERSION = 0x21;
#else
constexpr uint8_t INVERSION = 0x20;
#endif

struct Step {
    uint8_t code;
    uint8_t size;
    uint8_t bytes[3];
    uint8_t waitMs;
};

/** Starts an ST7796 with 16-bit color, with the values ESPHome uses for this chip. */
constexpr Step START[] = {
    {0x01, 0, {}, 120},                 // software reset: the chip's reset is tied to the board's own
    {0xF0, 1, {0xC3}, 0},               // open the extra commands
    {0xF0, 1, {0x96}, 0},
    {0xC5, 1, {0x1C}, 0},               // VCOM
    {0xB0, 1, {0x80}, 0},               // interface mode
    {0xB4, 1, {0x01}, 0},               // dot inversion
    {0xB6, 3, {0x80, 0x02, 0x3B}, 0},   // display function
    {0xB7, 1, {0xC6}, 0},               // entry mode
    {0xF0, 1, {0x69}, 0},               // close them again
    {0xF0, 1, {0x3C}, 0},
    {0x3A, 1, {0x55}, 0},               // 16 bits for each pixel
    {0x36, 1, {ORDER}, 0},
    {INVERSION, 0, {}, 0},
    {0x11, 0, {}, 120},                 // wake up
};

constexpr uint8_t DISPLAY_ON = 0x29;

}  // namespace

bool Sunton35::begin() {
    touches = xQueueCreate(TOUCHES_WAITING, sizeof(mirror::Touch));
    freeStrips = xSemaphoreCreateCounting(BUFFERS, BUFFERS);
    if (touches == nullptr || freeStrips == nullptr || !beginLight() || !beginGlass()) return false;
    if (!beginTouch()) {
        ESP_LOGE(TAG, "touch did not start");
        return true;
    }
    return xTaskCreate(touchTask, "touch", TOUCH_STACK_BYTES, this, 6, nullptr) == pdPASS;
}

bool Sunton35::beginGlass() {
    spi_bus_config_t bus = {};
    bus.sclk_io_num = PIN_CLOCK;
    bus.mosi_io_num = PIN_DATA;
    // Nothing is read back. GPIO 12, the data line from the glass, also sets the flash voltage at start.
    bus.miso_io_num = -1;
    bus.quadwp_io_num = -1;
    bus.quadhd_io_num = -1;
    bus.max_transfer_sz = mirror::STRIP_BYTES;
    if (spi_bus_initialize(SPI2_HOST, &bus, SPI_DMA_CH_AUTO) != ESP_OK) return false;
    esp_lcd_panel_io_spi_config_t config = {};
    config.cs_gpio_num = PIN_SELECT;
    config.dc_gpio_num = PIN_COMMAND;
    config.pclk_hz = GLASS_HZ;
    config.trans_queue_depth = GLASS_QUEUE;
    config.lcd_cmd_bits = 8;
    config.lcd_param_bits = 8;
    config.on_color_trans_done = onSent;
    config.user_ctx = this;
    if (esp_lcd_new_panel_io_spi(SPI2_HOST, &config, &glass) != ESP_OK) return false;
    for (uint8_t*& strip : strips) {
        strip = static_cast<uint8_t*>(heap_caps_malloc(mirror::STRIP_BYTES, MALLOC_CAP_DMA));
        if (strip == nullptr) return false;
    }
    for (const Step& step : START) {
        command(step.code, step.bytes, step.size);
        if (step.waitMs > 0) vTaskDelay(pdMS_TO_TICKS(step.waitMs));
    }
    command(DISPLAY_ON, nullptr, 0);
    return true;
}

bool Sunton35::beginLight() {
    ledc_timer_config_t timer = {};
    timer.speed_mode = LEDC_LOW_SPEED_MODE;
    timer.duty_resolution = LEDC_TIMER_10_BIT;
    timer.timer_num = LIGHT_TIMER;
    timer.freq_hz = LIGHT_HZ;
    timer.clk_cfg = LEDC_AUTO_CLK;
    ledc_channel_config_t channel = {};
    channel.gpio_num = PIN_LIGHT;
    channel.speed_mode = LEDC_LOW_SPEED_MODE;
    channel.channel = LIGHT_CHANNEL;
    channel.timer_sel = LIGHT_TIMER;
    return ledc_timer_config(&timer) == ESP_OK && ledc_channel_config(&channel) == ESP_OK;
}

bool Sunton35::beginTouch() {
    gpio_config_t reset = {};
    reset.pin_bit_mask = 1ULL << PIN_TOUCH_RESET;
    reset.mode = GPIO_MODE_OUTPUT;
    if (gpio_config(&reset) != ESP_OK) return false;
    gpio_set_level(PIN_TOUCH_RESET, 0);
    vTaskDelay(pdMS_TO_TICKS(TOUCH_RESET_MS));
    gpio_set_level(PIN_TOUCH_RESET, 1);
    vTaskDelay(pdMS_TO_TICKS(TOUCH_START_MS));
    i2c_master_bus_config_t config = {};
    config.i2c_port = I2C_NUM_0;
    config.sda_io_num = PIN_TOUCH_DATA;
    config.scl_io_num = PIN_TOUCH_CLOCK;
    config.clk_source = I2C_CLK_SRC_DEFAULT;
    config.glitch_ignore_cnt = 7;
    config.flags.enable_internal_pullup = true;
    i2c_master_bus_handle_t bus = nullptr;
    if (i2c_new_master_bus(&config, &bus) != ESP_OK) return false;
    // Its interrupt line picks the address at reset, and that line is not connected on this board.
    for (uint8_t address : TOUCH_ADDRESSES) {
        if (i2c_master_probe(bus, address, TOUCH_TIMEOUT_MS) != ESP_OK) continue;
        i2c_device_config_t device = {};
        device.dev_addr_length = I2C_ADDR_BIT_LEN_7;
        device.device_address = address;
        device.scl_speed_hz = TOUCH_HZ;
        ESP_LOGI(TAG, "touch at 0x%02x", address);
        return i2c_master_bus_add_device(bus, &device, &touchChip) == ESP_OK;
    }
    return false;
}

void Sunton35::command(uint8_t code, const uint8_t* bytes, size_t size) {
    if (esp_lcd_panel_io_tx_param(glass, code, bytes, size) != ESP_OK) ESP_LOGE(TAG, "command %02x not sent", code);
}

bool Sunton35::onSent(esp_lcd_panel_io_handle_t io, esp_lcd_panel_io_event_data_t* event, void* self) {
    (void)io;
    (void)event;
    BaseType_t isWoken = pdFALSE;
    xSemaphoreGiveFromISR(static_cast<Sunton35*>(self)->freeStrips, &isWoken);
    return isWoken == pdTRUE;
}

uint8_t* Sunton35::freeStrip() {
    if (!isHeld) xSemaphoreTake(freeStrips, portMAX_DELAY);
    isHeld = true;
    return strips[next];
}

void Sunton35::show(const mirror::StripHead& strip) {
    int right = strip.x + strip.width - 1;
    int bottom = strip.y + strip.height - 1;
    const uint8_t columns[] = {
        static_cast<uint8_t>(strip.x >> 8), static_cast<uint8_t>(strip.x), static_cast<uint8_t>(right >> 8), static_cast<uint8_t>(right),
    };
    const uint8_t rows[] = {
        static_cast<uint8_t>(strip.y >> 8), static_cast<uint8_t>(strip.y), static_cast<uint8_t>(bottom >> 8), static_cast<uint8_t>(bottom),
    };
    command(SET_COLUMNS, columns, sizeof(columns));
    command(SET_ROWS, rows, sizeof(rows));
    isHeld = false;
    if (esp_lcd_panel_io_tx_color(glass, WRITE_PIXELS, strips[next], strip.pixelBytes()) != ESP_OK) {
        ESP_LOGE(TAG, "strip not sent");
        xSemaphoreGive(freeStrips);
    }
    next = (next + 1) % BUFFERS;
}

void Sunton35::finish() {
    int mine = isHeld ? BUFFERS - 1 : BUFFERS;
    for (int index = 0; index < mine; index++) xSemaphoreTake(freeStrips, portMAX_DELAY);
    for (int index = 0; index < mine; index++) xSemaphoreGive(freeStrips);
}

void Sunton35::light(int percent) {
    int duty = std::clamp(percent, 0, PERCENT) * LIGHT_FULL / PERCENT;
    ledc_set_duty(LEDC_LOW_SPEED_MODE, LIGHT_CHANNEL, static_cast<uint32_t>(duty));
    ledc_update_duty(LEDC_LOW_SPEED_MODE, LIGHT_CHANNEL);
}

void Sunton35::touchTask(void* self) {
    while (true) {
        static_cast<Sunton35*>(self)->pollTouch();
        vTaskDelay(pdMS_TO_TICKS(TOUCH_EVERY_MS));
    }
}

/** Queues where a finger lands, and when it leaves. */
void Sunton35::pollTouch() {
    // The state, then the first finger: a number, and the place with the low byte first.
    uint8_t said[6] = {};
    if (i2c_master_transmit_receive(touchChip, TOUCH_STATE, sizeof(TOUCH_STATE), said, sizeof(said), TOUCH_TIMEOUT_MS) != ESP_OK) return;
    if ((said[0] & TOUCH_READY) == 0) return;
    i2c_master_transmit(touchChip, TOUCH_CLEAR, sizeof(TOUCH_CLEAR), TOUCH_TIMEOUT_MS);
    bool isDown = (said[0] & TOUCH_COUNT) > 0;
    if (isDown) {
        lastX = std::clamp(said[2] | said[3] << 8, 0, WIDTH - 1);
        lastY = std::clamp(said[4] | said[5] << 8, 0, HEIGHT - 1);
        if (IS_UPSIDE_DOWN) {
            lastX = WIDTH - 1 - lastX;
            lastY = HEIGHT - 1 - lastY;
        }
    }
    if (isDown == wasDown) return;
    wasDown = isDown;
    mirror::Touch touch{isDown, lastX, lastY, frame};
    xQueueSend(touches, &touch, 0);
}

bool Sunton35::nextTouch(mirror::Touch* touch) {
    return xQueueReceive(touches, touch, 0) == pdTRUE;
}

void Sunton35::frameShown(uint32_t shown) {
    frame = shown;
}

int64_t Sunton35::nowUs() {
    return esp_timer_get_time();
}

void Sunton35::fillRandom(uint8_t* bytes, size_t size) {
    esp_fill_random(bytes, size);
}

std::string Sunton35::address() {
    esp_netif_ip_info_t info = {};
    esp_netif_t* station = esp_netif_get_handle_from_ifkey("WIFI_STA_DEF");
    if (station == nullptr || !esp_netif_is_netif_up(station)) return {};
    if (esp_netif_get_ip_info(station, &info) != ESP_OK || info.ip.addr == 0) return {};
    char text[16];
    esp_ip4addr_ntoa(&info.ip, text, sizeof(text));
    return text;
}

void Sunton35::log(const std::string& line) {
    ESP_LOGI(TAG, "%s", line.c_str());
}
