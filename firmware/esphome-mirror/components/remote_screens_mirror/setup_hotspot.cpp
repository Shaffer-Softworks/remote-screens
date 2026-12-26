#include "setup_hotspot.h"

#ifdef REMOTE_SCREENS_MIRROR_HOTSPOT

#include <bootloader_random.h>
#include <esp_random.h>

#include <cstdio>

#include "esphome/components/wifi/wifi_component.h"
#include "esphome/core/helpers.h"

namespace esphome::remote_screens_mirror {

/** Letters and digits that are not taken for one another, 32 of them so that each stands for five random bits. */
static constexpr char SIGNS[] = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
static constexpr size_t SIGN_COUNT = sizeof(SIGNS) - 1;
static constexpr size_t PASSWORD_LENGTH = 12;
static constexpr size_t MAC_BYTES = 6;
static_assert(SIGN_COUNT == 32);

void SetupHotspot::setup() {
  uint8_t mac[MAC_BYTES];
  get_mac_address_raw(mac);
  char name[sizeof("PANEL-000000")];
  snprintf(name, sizeof(name), "PANEL-%02X%02X%02X", mac[3], mac[4], mac[5]);

  uint8_t random[PASSWORD_LENGTH];
  // The radio is still off, and without it the random numbers need another source.
  bootloader_random_enable();
  esp_fill_random(random, sizeof(random));
  bootloader_random_disable();

  this->hotspot_.name = name;
  for (uint8_t byte : random) this->hotspot_.password += SIGNS[byte % SIGN_COUNT];

  wifi::WiFiAP network = wifi::global_wifi_component->get_ap();
  network.set_ssid(this->hotspot_.name);
  network.set_password(this->hotspot_.password);
  wifi::global_wifi_component->set_ap(network);
}

Hotspot SetupHotspot::shown() const { return wifi::global_wifi_component->is_ap_active() ? this->hotspot_ : Hotspot{}; }

}  // namespace esphome::remote_screens_mirror

#endif
