#include <WiFi.h>
#include <esp_now.h>
#include <esp_wifi.h>
#include <Preferences.h>
#include <esp_arduino_version.h>
Preferences prefs;
struct Packet { uint32_t magic; uint8_t type,state; uint32_t seq; };
const uint32_t MAGIC=0x50524956;
uint8_t broadcastMac[]={255,255,255,255,255,255}, hub[6];
volatile bool received=false;
Packet incoming;
uint8_t sender[6];
bool paired=false, activeLow=true;
int pin=5, channel=1;
unsigned long last=0, seen=0;
uint32_t seq=0;
portMUX_TYPE mux=portMUX_INITIALIZER_UNLOCKED;
#if ESP_ARDUINO_VERSION_MAJOR >= 3
void rx(const esp_now_recv_info_t *info,const uint8_t *data,int len){
 const uint8_t *mac=info->src_addr;
#else
void rx(const uint8_t *mac,const uint8_t *data,int len){
#endif
 if(len!=sizeof(Packet))return;
 Packet p; memcpy(&p,data,len); if(p.magic!=MAGIC || (p.type!=2 && p.type!=3))return;
 portENTER_CRITICAL(&mux); incoming=p;memcpy(sender,mac,6);received=true;portEXIT_CRITICAL(&mux);
}
void peer(const uint8_t *mac){if(esp_now_is_peer_exist(mac))return;esp_now_peer_info_t p={};memcpy(p.peer_addr,mac,6);p.channel=0;p.encrypt=false;esp_now_add_peer(&p);}
void report(){Packet p={MAGIC,1,(uint8_t)(digitalRead(pin)==(activeLow?LOW:HIGH)),++seq};esp_now_send(paired?hub:broadcastMac,(uint8_t*)&p,sizeof(p));}
void setup(){
 Serial.begin(115200); delay(1200);
 pin=5; activeLow=true;
 Serial.println("PRIVA C3 Relay GPIO5 Active LOW");
 if(!GPIO_IS_VALID_OUTPUT_GPIO(pin)){pin=-1;return;}
 digitalWrite(pin,activeLow?HIGH:LOW);pinMode(pin,OUTPUT);digitalWrite(pin,activeLow?HIGH:LOW);

 WiFi.mode(WIFI_STA);WiFi.disconnect();esp_wifi_set_channel(channel,WIFI_SECOND_CHAN_NONE);
 if(esp_now_init()!=ESP_OK){Serial.println("ESP-NOW init failed");pin=-1;return;}peer(broadcastMac);esp_now_register_recv_cb(rx); Serial.println("Searching for Hub");
}
void loop(){
 if(pin<0){delay(100);return;}
 Packet p;uint8_t mac[6];bool ready;
 portENTER_CRITICAL(&mux);ready=received;if(ready){p=incoming;memcpy(mac,sender,6);received=false;}portEXIT_CRITICAL(&mux);
 if(ready){
 if(!paired && p.type==2){memcpy(hub,mac,6);peer(hub);paired=true;seen=millis();Serial.println("Hub paired");report();}
 if(paired && !memcmp(hub,mac,6)){seen=millis();if(p.type==3 && p.state<=1){digitalWrite(pin,(p.state!=activeLow)?HIGH:LOW);report();}}
 }
 if(paired && millis()-seen>10000){paired=false;esp_now_del_peer(hub);Serial.println("Hub lost; searching");}
 if(millis()-last> (paired?1000:800)){last=millis();if(!paired){channel=channel%13+1;esp_wifi_set_channel(channel,WIFI_SECOND_CHAN_NONE);}report();}
 delay(10);
}
