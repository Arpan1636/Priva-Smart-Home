#include <WiFi.h>
#include <esp_now.h>
#include <esp_wifi.h>
#include <esp_arduino_version.h>
// Set to 1, 2, 3, 4 or 5 before uploading.
constexpr uint8_t RELAY_COUNT=5;
constexpr bool ACTIVE_LOW=true;
const uint8_t pins[]={5,3,4,6,7};
static_assert(RELAY_COUNT>=1 && RELAY_COUNT<=5,"Invalid relay count");
struct Packet {uint32_t magic; uint8_t type,state,output,reserved; uint32_t seq;};
static_assert(sizeof(Packet)==12,"Packet layout");
constexpr uint32_t MAGIC=0x50524956;
struct Event {Packet p; uint8_t mac[6];};
QueueHandle_t events;
uint8_t broadcastMac[]={255,255,255,255,255,255},hub[6];
bool paired=false,ready=false;
uint8_t channel=1,nextOutput=0;
uint32_t seq=0,last=0,seen=0;
#if ESP_ARDUINO_VERSION_MAJOR >= 3
void rx(const esp_now_recv_info_t *info,const uint8_t *data,int len){
 const uint8_t *mac=info->src_addr;
#else
void rx(const uint8_t *mac,const uint8_t *data,int len){
#endif
 if(len!=sizeof(Packet))return;
 Event e;memcpy(&e.p,data,len);memcpy(e.mac,mac,6);
 if(e.p.magic==MAGIC && (e.p.type==2 || (e.p.type==5 && e.p.output<RELAY_COUNT && e.p.state<=1)))xQueueSend(events,&e,0);
}
bool peer(const uint8_t *mac){
 if(esp_now_is_peer_exist(mac))return true;
 esp_now_peer_info_t p={};memcpy(p.peer_addr,mac,6);p.channel=0;p.encrypt=false;
 return esp_now_add_peer(&p)==ESP_OK;
}
void report(uint8_t i){
 Packet p={MAGIC,4,(uint8_t)(digitalRead(pins[i])==(ACTIVE_LOW?LOW:HIGH)),i,0,++seq};
 esp_now_send(paired?hub:broadcastMac,(uint8_t*)&p,sizeof(p));
}
void setup(){
 for(uint8_t i=0;i<RELAY_COUNT;i++){digitalWrite(pins[i],ACTIVE_LOW?HIGH:LOW);pinMode(pins[i],OUTPUT);digitalWrite(pins[i],ACTIVE_LOW?HIGH:LOW);}
 Serial.begin(115200);
 WiFi.mode(WIFI_STA);WiFi.disconnect();
 events=xQueueCreate(16,sizeof(Event));
 if(!events || esp_now_init()!=ESP_OK || !peer(broadcastMac)){Serial.println("Radio init failed");return;}
 esp_now_register_recv_cb(rx);ready=true;
}
void loop(){
 if(!ready){delay(100);return;}
 Event e;
 while(xQueueReceive(events,&e,0)==pdTRUE){
 if(!paired && e.p.type==2 && peer(e.mac)){memcpy(hub,e.mac,6);paired=true;seen=millis();nextOutput=0;Serial.println("Hub paired");}
 if(paired && !memcmp(hub,e.mac,6)){
 seen=millis();
 if(e.p.type==5){digitalWrite(pins[e.p.output],(bool(e.p.state)!=ACTIVE_LOW)?HIGH:LOW);report(e.p.output);}
 }
 }
 if(paired && millis()-seen>10000){paired=false;esp_now_del_peer(hub);Serial.println("Hub lost");}
 if(millis()-last>=(paired?200:800)){
 last=millis();
 if(!paired){channel=channel%13+1;esp_wifi_set_channel(channel,WIFI_SECOND_CHAN_NONE);report(0);}
 else {report(nextOutput);nextOutput=(nextOutput+1)%RELAY_COUNT;}
 }
 delay(5);
}
