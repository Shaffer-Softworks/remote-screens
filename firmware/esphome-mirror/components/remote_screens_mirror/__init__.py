"""Shows a Remote Screens page that a bridge draws, on any display ESPHome can drive."""

import esphome.codegen as cg
from esphome.components import display, light, socket, touchscreen
from esphome.components.const import BYTE_ORDER_BIG
from esphome.components.display import CONF_SHOW_TEST_CARD
import esphome.config_validation as cv
from esphome.const import CONF_DISPLAY, CONF_ID, CONF_KEY, CONF_PORT
from esphome.core import CORE, CoroPriority, coroutine_with_priority

DEPENDENCIES = ["display", "esp32", "network"]
AUTO_LOAD = ["socket"]
# LVGL would draw over the page.
CONFLICTS_WITH = ["lvgl"]

CONF_BACKLIGHT = "backlight"
CONF_ROUND = "round"
CONF_TOUCHSCREEN = "touchscreen"

DEFAULT_PORT = 18300
KEY_DIGITS = 64

RemoteScreensMirror = cg.esphome_ns.namespace("remote_screens_mirror").class_(
    "RemoteScreensMirror", cg.Component, touchscreen.TouchListener
)


def _key(value):
    value = cv.string_strict(value)
    if len(value) != KEY_DIGITS or any(digit not in "0123456789abcdefABCDEF" for digit in value):
        raise cv.Invalid(f"The key has to be {KEY_DIGITS} hexadecimal digits")
    if set(value) == {"0"}:
        raise cv.Invalid("The key cannot be all zeros")
    return value


def _consume_sockets(config):
    # The bridge's connection, and a second one that is waiting for its turn.
    socket.consume_sockets(2, "remote_screens_mirror")(config)
    socket.consume_sockets(1, "remote_screens_mirror", socket.SocketType.TCP_LISTEN)(config)
    return config


CONFIG_SCHEMA = cv.All(
    cv.Schema(
        {
            cv.GenerateID(): cv.declare_id(RemoteScreensMirror),
            cv.Required(CONF_DISPLAY): cv.use_id(display.Display),
            cv.Optional(CONF_TOUCHSCREEN): cv.use_id(touchscreen.Touchscreen),
            cv.Optional(CONF_BACKLIGHT): cv.use_id(light.LightState),
            cv.Required(CONF_KEY): cv.sensitive(_key),
            cv.Optional(CONF_PORT, default=DEFAULT_PORT): cv.port,
            cv.Optional(CONF_ROUND, default=False): cv.boolean,
        }
    ).extend(cv.COMPONENT_SCHEMA),
    _consume_sockets,
)


def _final_validate(config):
    screen = display.get_display_metadata(config[CONF_DISPLAY])
    if screen.has_writer:
        raise cv.Invalid(
            "The display draws something itself. Remove its lambda, pages, show_test_card and auto_clear_enabled: true",
            path=[CONF_DISPLAY],
        )
    if screen.rotation != 0 and not screen.has_hardware_rotation:
        raise cv.Invalid("This display cannot turn the picture by itself. Remove its rotation", path=[CONF_DISPLAY])
    return config


FINAL_VALIDATE_SCHEMA = _final_validate


def _leave_out_test_card(display_id):
    """ESPHome adds a test card, and a buffer for the whole screen, to a display that nothing else draws on."""
    for entry in CORE.config[CONF_DISPLAY]:
        if entry[CONF_ID].id == display_id.id:
            entry[CONF_SHOW_TEST_CARD] = False


# Before the displays, which read the setting that this takes out.
@coroutine_with_priority(CoroPriority.CORE)
async def to_code(config):
    _leave_out_test_card(config[CONF_DISPLAY])
    var = cg.new_Pvariable(config[CONF_ID])
    await cg.register_component(var, config)
    cg.add(var.set_key(config[CONF_KEY]))
    cg.add(var.set_port(config[CONF_PORT]))
    cg.add(var.set_round(config[CONF_ROUND]))
    screen = await cg.get_variable(config[CONF_DISPLAY])
    metadata = display.get_display_metadata(config[CONF_DISPLAY])
    cg.add(var.set_display(screen, metadata.byte_order == BYTE_ORDER_BIG))
    if touch_id := config.get(CONF_TOUCHSCREEN):
        touch = await cg.get_variable(touch_id)
        cg.add(touch.register_listener(var))
        cg.add(var.set_has_touch(True))
    if light_id := config.get(CONF_BACKLIGHT):
        cg.add(var.set_backlight(await cg.get_variable(light_id)))
        cg.add_define("REMOTE_SCREENS_MIRROR_BACKLIGHT")
