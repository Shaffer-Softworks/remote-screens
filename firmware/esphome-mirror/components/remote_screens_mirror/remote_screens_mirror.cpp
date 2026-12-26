#include "remote_screens_mirror.h"

#include <esp_timer.h>

#include <algorithm>
#include <new>
#include <utility>

#include "esphome/components/network/util.h"
#include "esphome/core/application.h"
#include "esphome/core/log.h"

namespace esphome::remote_screens_mirror {

static const char *const TAG = "remote_screens_mirror";

/** How long one turn of the loop may go on drawing, so that the rest of ESPHome is not kept waiting. */
static constexpr uint32_t TURN_MS = 20;

/** Touches that nobody has taken yet. More than this means that the connection hangs. */
static constexpr size_t TOUCH_LIMIT = 16;
static constexpr float FULL_LIGHT = 100.0f;

void RemoteScreensMirror::setup() {
  mirror::Key key;
  if (!mirror::readKey(this->key_, &key)) {
    this->mark_failed(LOG_STR("The key is wrong"));
    return;
  }
  int width = this->display_->get_width();
  int height = this->display_->get_height();
  auto shape = this->round_ ? mirror::Shape::ROUND : mirror::Shape::RECTANGLE;
  this->strip_.reset(new (std::nothrow) uint8_t[mirror::STRIP_BYTES]);
  this->board_loop_.reset(new (std::nothrow) BoardLoop(this, key, width, height, shape, this->has_touch_));
  if (this->strip_ == nullptr || this->board_loop_ == nullptr) {
    this->mark_failed(LOG_STR("Not enough memory"));
    return;
  }
  if (!this->board_loop_->listenOn(this->port_)) this->mark_failed(LOG_STR("The port did not open"));
}

void RemoteScreensMirror::loop() {
  uint32_t started = millis();
  while (this->board_loop_->step(0) && millis() - started < TURN_MS) {
    App.feed_wdt();
  }
  // Without this, ESPHome sleeps between turns, and a page would take several times as long.
  if (this->board_loop_->isConnected()) {
    this->fast_loop_.start();
  } else {
    this->fast_loop_.stop();
  }
}

void RemoteScreensMirror::dump_config() {
  ESP_LOGCONFIG(TAG,
                "Remote Screens mirror:\n"
                "  Port: %u\n"
                "  Screen: %dx%d%s\n"
                "  Touch: %s\n"
                "  Byte order: %s",
                this->port_, this->display_->get_width(), this->display_->get_height(), this->round_ ? ", round" : "",
                YESNO(this->has_touch_), this->big_endian_ ? "big endian" : "little endian");
}

void RemoteScreensMirror::touch(touchscreen::TouchPoint point) {
  this->touch_x_ = std::clamp<int>(point.x, 0, this->display_->get_width() - 1);
  this->touch_y_ = std::clamp<int>(point.y, 0, this->display_->get_height() - 1);
  this->add_touch_(true);
}

void RemoteScreensMirror::release() { this->add_touch_(false); }

void RemoteScreensMirror::add_touch_(bool is_down) {
  if (this->touches_.size() >= TOUCH_LIMIT) this->touches_.pop_front();
  this->touches_.push_back({is_down, this->touch_x_, this->touch_y_, this->frame_});
}

bool RemoteScreensMirror::nextTouch(mirror::Touch *touch) {
  if (this->touches_.empty()) return false;
  *touch = this->touches_.front();
  this->touches_.pop_front();
  return true;
}

int64_t RemoteScreensMirror::nowUs() { return esp_timer_get_time(); }

void RemoteScreensMirror::fillRandom(uint8_t *bytes, size_t size) { random_bytes(bytes, size); }

void RemoteScreensMirror::show(const mirror::StripHead &strip) {
  uint8_t *pixels = this->strip_.get();
  if (!this->big_endian_) {
    for (size_t at = 0; at < strip.pixelBytes(); at += mirror::BYTES_PER_PIXEL) std::swap(pixels[at], pixels[at + 1]);
  }
  this->display_->draw_pixels_at(strip.x, strip.y, strip.width, strip.height, pixels, display::COLOR_ORDER_RGB,
                                 display::COLOR_BITNESS_565, this->big_endian_);
}

void RemoteScreensMirror::light(int percent) {
#ifdef REMOTE_SCREENS_MIRROR_BACKLIGHT
  auto call = this->backlight_->make_call();
  call.set_state(percent > 0);
  if (percent > 0) call.set_brightness(static_cast<float>(percent) / FULL_LIGHT);
  call.set_transition_length(0);
  call.set_save(false);
  call.perform();
#endif
}

std::string RemoteScreensMirror::address() {
  if (!network::is_connected()) return {};
  char text[network::IP_ADDRESS_BUFFER_SIZE];
  for (const auto &address : network::get_ip_addresses()) {
    if (address.is_ip4()) return address.str_to(text);
  }
  return {};
}

void RemoteScreensMirror::log(const std::string &line) { ESP_LOGI(TAG, "%s", line.c_str()); }

}  // namespace esphome::remote_screens_mirror
