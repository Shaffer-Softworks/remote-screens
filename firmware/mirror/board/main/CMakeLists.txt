idf_component_register(
    SRCS "main.cpp" "sunton_35.cpp" "board_loop.cpp" "notice.cpp" "../../protocol/mirror_protocol.cpp"
    INCLUDE_DIRS "." "../../protocol"
    REQUIRES nvs_flash esp_wifi esp_event esp_netif esp_lcd esp_timer
             esp_driver_gpio esp_driver_i2c esp_driver_ledc esp_driver_spi
)
