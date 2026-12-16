#include <WiFi.h>
#include <WebServer.h>
#include <esp_now.h>
#include <esp_wifi.h>
WebServer server(80);
struct Message { uint8_t relay; uint8_t state; };
const uint8_t dest[6]={255,255,255,255,255,255};
void status(){server.send(200,"application/json","{\"hub\":true}");}
void control(){if(server.arg("id")!="1"){server.send(400,"text/plain","Invalid relay");return;}Message m={1,(uint8_t)(server.arg("state")=="1")};esp_err_t e=esp_now_send(dest,(uint8_t*)&m,sizeof(m));server.send(e==ESP_OK?200:503,"text/plain",e==ESP_OK?"Sent (not acknowledged)":"Send failed");}
void setup(){Serial.begin(115200);WiFi.mode(WIFI_AP_STA);WiFi.softAP("PRIVA-HUB","priva1234",6);esp_wifi_set_channel(6,WIFI_SECOND_CHAN_NONE);if(esp_now_init()!=ESP_OK)return;esp_now_peer_info_t p={};memcpy(p.peer_addr,dest,6);p.channel=6;esp_now_add_peer(&p);server.on("/api/status",status);server.on("/api/relay",control);server.begin();}
void loop(){server.handleClient();}
