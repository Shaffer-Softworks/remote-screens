#pragma once

#include "esphome/core/defines.h"
#ifdef REMOTE_SCREENS_MIRROR_HOTSPOT

#include "board_loop.h"
#include "esphome/core/component.h"

namespace esphome::remote_screens_mirror {

/** Gives the panel's own Wi-Fi network a name, and a password that nobody can know without seeing the glass. */
class SetupHotspot : public Component {
 public:
  void setup() override;
  /** Before Wi-Fi, which opens the network with what it finds then. */
  float get_setup_priority() const override { return setup_priority::WIFI + 2.0f; }

  /** What to put on the glass while the network is open. */
  Hotspot shown() const;

 protected:
  Hotspot hotspot_;
};

}  // namespace esphome::remote_screens_mirror

#endif
