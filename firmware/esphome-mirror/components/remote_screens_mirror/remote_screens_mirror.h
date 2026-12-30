#pragma once

#include <deque>
#include <memory>
#include <string>

#include "board_loop.h"
#include "esphome/components/display/display.h"
#include "esphome/components/touchscreen/touchscreen.h"
#include "esphome/core/component.h"
#include "esphome/core/defines.h"
#include "esphome/core/helpers.h"
#include "esphome/core/preferences.h"
#ifdef REMOTE_SCREENS_MIRROR_HOTSPOT
#include "setup_hotspot.h"
#endif
#ifdef REMOTE_SCREENS_MIRROR_BACKLIGHT
#include "esphome/components/light/light_state.h"
#endif

namespace esphome::remote_screens_mirror {

/** Lets [BoardLoop] use the display, touchscreen and light that ESPHome drives. Everything runs in ESPHome's loop. */
class RemoteScreensMirror : public Component, public touchscreen::TouchListener, public Hardware {
 public:
  void set_port(uint16_t port) { this->port_ = port; }
  void set_round(bool round) { this->round_ = round; }

  /** A finger that is back within this time was never away. */
  void set_lift_delay(uint32_t milliseconds) { this->lift_delay_ = milliseconds; }
  void set_display(display::Display *display, bool big_endian) {
    this->display_ = display;
    this->big_endian_ = big_endian;
  }
#ifdef REMOTE_SCREENS_MIRROR_BACKLIGHT
  void set_backlight(light::LightState *backlight) { this->backlight_ = backlight; }
#endif

#ifdef REMOTE_SCREENS_MIRROR_HOTSPOT
  void set_hotspot(SetupHotspot *hotspot) { this->hotspot_ = hotspot; }
  Hotspot hotspot() override { return this->hotspot_->shown(); }
#endif

#ifdef USE_WIFI
  bool hasSignal() override { return true; }
  int signal() override;
#endif

  void setup() override;
  void loop() override;
  void dump_config() override;
  float get_setup_priority() const override { return setup_priority::AFTER_WIFI; }

  void touch(touchscreen::TouchPoint point) override;
  void update(const touchscreen::TouchPoints_t &points) override;
  void release() override;

  int64_t nowUs() override;
  void fillRandom(uint8_t *bytes, size_t size) override;
  uint8_t *freeStrip() override { return this->strip_.get(); }
  void show(const mirror::StripHead &strip) override;
  // Every display driver returns only when it is done with the pixels.
  void finish() override {}
  void light(int percent) override;
  bool nextTouch(mirror::Touch *touch) override;
  void frameShown(uint32_t frame) override { this->frame_ = frame; }
  std::string address() override;
  bool saveKey(const mirror::Key &key) override;
  bool saveTurn(int quarters) override;
  void log(const std::string &line) override;

 protected:
  void add_touch_(bool is_down);
  void lift_();
  void place_(const touchscreen::TouchPoint &point);

  ESPPreferenceObject key_store_;
  ESPPreferenceObject turn_store_;
  uint16_t port_{0};
  bool round_{false};
  bool big_endian_{true};
  display::Display *display_{nullptr};
#ifdef REMOTE_SCREENS_MIRROR_BACKLIGHT
  light::LightState *backlight_{nullptr};
#endif
#ifdef REMOTE_SCREENS_MIRROR_HOTSPOT
  SetupHotspot *hotspot_{nullptr};
#endif
  std::unique_ptr<BoardLoop> board_loop_;
  std::unique_ptr<uint8_t[]> strip_;
  HighFrequencyLoopRequester fast_loop_;
  std::deque<mirror::Touch> touches_;
  int touch_x_{0};
  int touch_y_{0};

  // The finger that is followed, and where it was when the bridge last heard of it.
  bool is_down_{false};
  uint8_t finger_{0};
  int told_x_{0};
  int told_y_{0};
  uint32_t told_at_{0};
  uint32_t lift_delay_{0};
  bool is_lifting_{false};
  uint32_t frame_{0};
};

}  // namespace esphome::remote_screens_mirror
