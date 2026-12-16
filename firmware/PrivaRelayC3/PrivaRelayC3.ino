#include <WiFi.h>
#include <esp_now.h>
#include <esp_wifi.h>
#define RELAY_PIN 5
struct Message { uint8_t relay; uint8_t state; };
void received(const esp_now_recv_info_t *info,const uint8_t *data,int len){if(len!=sizeof(Message))return;Message m;memcpy(&m,data,sizeof(m));if(m.relay==1)digitalWrite(RELAY_PIN,m.state?LOW:HIGH);}
void setup(){pinMode(RELAY_PIN,OUTPUT);digitalWrite(RELAY_PIN,HIGH);WiFi.mode(WIFI_STA);esp_wifi_set_channel(6,WIFI_SECOND_CHAN_NONE);if(esp_now_init()==ESP_OK)esp_now_register_recv_cb(received);}
void loop(){delay(1000);}
