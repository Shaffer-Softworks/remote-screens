#include "remote_screens_mirror.h"

#include <esp_timer.h>

#include <algorithm>
#include <cstdlib>
#include <new>
#include <utility>

#include "esphome/components/network/util.h"
#include "esphome/core/application.h"
#include "esphome/core/log.h"
#ifdef USE_WIFI
#include "esphome/components/wifi/wifi_component.h"
#endif

namespace esphome::remote_screens_mirror {

static const char *const TAG = "remote_screens_mirror";

/** How long one turn of the loop may go on drawing, so that the rest of ESPHome is not kept waiting. */
static constexpr uint32_t TURN_MS = 20;

/** Touches that nobody has taken yet. More than this means that the connection hangs. */
static constexpr size_t TOUCH_LIMIT = 16;

static const char *const LIFT = "lift";

/** The bridge hears of a move of this many pixels, no more often than this. */
static constexpr int MOVE_PIXELS = 8;
static constexpr uint32_t MOVE_EVERY_MS = 40;
static constexpr float FULL_LIGHT = 100.0f;

/** Where the key is in the board's own storage. */
static constexpr uint32_t KEY_ID = 0x52534D4B;

/** And how far the page is turned. */
static constexpr uint32_t TURN_ID = 0x52534D54;

void RemoteScreensMirror::setup() {
  this->key_store_ = global_preferences->make_preference<mirror::Key>(KEY_ID, true);
  mirror::Key key{};
  // Nothing saved is a board that has not been paired.
  if (!this->key_store_.load(&key)) key = {};
  this->turn_store_ = global_preferences->make_preference<uint8_t>(TURN_ID, true);
  uint8_t turn = 0;
  if (!this->turn_store_.load(&turn)) turn = 0;
  int width = this->display_->get_width();
  int height = this->display_->get_height();
  auto shape = this->round_ ? mirror::Shape::ROUND : mirror::Shape::RECTANGLE;
  this->strip_.reset(new (std::nothrow) uint8_t[mirror::STRIP_BYTES]);
  this->board_loop_.reset(new (std::nothrow) BoardLoop(this, key, width, height, shape, true, turn));
  mirror::wipe(key.data(), key.size());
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
                "  Paired: %s\n"
                "  Byte order: %s",
                this->port_, this->display_->get_width(), this->display_->get_height(), this->round_ ? ", round" : "",
                YESNO(this->board_loop_ != nullptr && this->board_loop_->isPaired()), this->big_endian_ ? "big endian" : "little endian");
}

void RemoteScreensMirror::touch(touchscreen::TouchPoint point) {
  if (this->is_lifting_) {
    this->is_lifting_ = false;
    this->cancel_timeout(LIFT);
    this->finger_ = point.id;
    this->place_(point);
    return;
  }
  this->place_(point);
  this->is_down_ = true;
  this->finger_ = point.id;
  this->told_x_ = this->touch_x_;
  this->told_y_ = this->touch_y_;
  this->told_at_ = millis();
  this->add_touch_(true);
}

void RemoteScreensMirror::update(const touchscreen::TouchPoints_t &points) {
  // Also called just before a touch, and for other fingers.
  if (!this->is_down_) return;
  for (const auto &point : points) {
    if (point.id == this->finger_) this->place_(point);
  }
  int moved = std::max(std::abs(this->touch_x_ - this->told_x_), std::abs(this->touch_y_ - this->told_y_));
  if (moved < MOVE_PIXELS || millis() - this->told_at_ < MOVE_EVERY_MS) return;
  this->told_x_ = this->touch_x_;
  this->told_y_ = this->touch_y_;
  this->told_at_ = millis();
  mirror::Touch move{true, this->touch_x_, this->touch_y_, this->frame_, true};
  // Only the last place counts, so moves never push out a touch.
  if (!this->touches_.empty() && this->touches_.back().isMove) {
    this->touches_.back() = move;
  } else if (this->touches_.size() < TOUCH_LIMIT) {
    this->touches_.push_back(move);
  }
}

void RemoteScreensMirror::release() {
  if (this->lift_delay_ == 0) {
    this->lift_();
    return;
  }
  this->is_lifting_ = true;
  this->set_timeout(LIFT, this->lift_delay_, [this]() { this->lift_(); });
}

void RemoteScreensMirror::lift_() {
  this->is_lifting_ = false;
  this->is_down_ = false;
  this->add_touch_(false);
}

void RemoteScreensMirror::place_(const touchscreen::TouchPoint &point) {
  this->touch_x_ = std::clamp<int>(point.x, 0, this->display_->get_width() - 1);
  this->touch_y_ = std::clamp<int>(point.y, 0, this->display_->get_height() - 1);
}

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

#ifdef USE_WIFI
int RemoteScreensMirror::signal() {
  int8_t strength = wifi::global_wifi_component->wifi_rssi();
  return strength == wifi::WIFI_RSSI_DISCONNECTED ? 0 : strength;
}
#endif

bool RemoteScreensMirror::saveKey(const mirror::Key &key) {
  // Written at once, as somebody may pull the plug right after pairing.
  return this->key_store_.save(&key) && global_preferences->sync();
}

bool RemoteScreensMirror::saveTurn(int quarters) {
  auto turn = static_cast<uint8_t>(quarters);
  return this->turn_store_.save(&turn) && global_preferences->sync();
}

void RemoteScreensMirror::log(const std::string &line) { ESP_LOGI(TAG, "%s", line.c_str()); }

}  // namespace esphome::remote_screens_mirror
