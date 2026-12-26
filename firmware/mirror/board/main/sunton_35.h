#pragma once

#include <atomic>
#include <string>

#include "board_loop.h"
#include "driver/i2c_master.h"
#include "esp_lcd_panel_io.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"

/** The Sunton ESP32-3248S035C: a 320x480 ST7796 over SPI, and a GT911 for touch. */
class Sunton35 : public Hardware {
public:
    static constexpr int WIDTH = 320;
    static constexpr int HEIGHT = 480;

    /** Starts the glass, dark. Without touch it still draws. */
    bool begin();

    int64_t nowUs() override;
    void fillRandom(uint8_t* bytes, size_t size) override;
    uint8_t* freeStrip() override;
    void show(const mirror::StripHead& strip) override;
    void finish() override;
    void light(int percent) override;
    bool nextTouch(mirror::Touch* touch) override;
    void frameShown(uint32_t frame) override;
    std::string address() override;
    void log(const std::string& line) override;

private:
    static bool onSent(esp_lcd_panel_io_handle_t io, esp_lcd_panel_io_event_data_t* event, void* self);
    static void touchTask(void* self);
    bool beginGlass();
    bool beginLight();
    bool beginTouch();
    void pollTouch();
    void command(uint8_t code, const uint8_t* bytes, size_t size);

    esp_lcd_panel_io_handle_t glass = nullptr;
    uint8_t* strips[2] = {};
    int next = 0;
    bool isHeld = false;
    SemaphoreHandle_t freeStrips = nullptr;

    i2c_master_dev_handle_t touchChip = nullptr;
    QueueHandle_t touches = nullptr;
    std::atomic<uint32_t> frame{0};
    bool wasDown = false;
    int lastX = 0;
    int lastY = 0;
};
