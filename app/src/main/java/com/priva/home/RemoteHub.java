package com.priva.home;

import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.json.*;
import java.util.HashMap;
import java.util.Map;

/** Remote transport. Credentials must be scoped to this hub by broker ACLs. */
final class RemoteHub implements AutoCloseable {
 private MqttClient client;
 private final java.util.concurrent.Executor callbackQueue=java.util.concurrent.Executors.newSingleThreadExecutor();
 private String base;
 private long heartbeat;
 private final Map<String,String> states=new HashMap<>();
 private final Map<String,Long> seen=new HashMap<>();
 private static long now(){return android.os.SystemClock.elapsedRealtime();}
 synchronized void connect(String hubId,String username,String password) throws MqttException {
  if(!hubId.matches("[A-Fa-f0-9]{12}") || username.isEmpty() || password.isEmpty()) throw new IllegalArgumentException("Invalid cloud configuration");
  close();
  base="priva/"+hubId.toUpperCase(java.util.Locale.ROOT);
  client=new MqttClient("ssl://bf86cbfc.ala.asia-southeast1.emqxsl.com:8883",MqttClient.generateClientId(),new MemoryPersistence());
  client.setCallback(new MqttCallback(){
   public void connectionLost(Throwable cause){callbackQueue.execute(()->{synchronized(RemoteHub.this){heartbeat=0;states.clear();seen.clear();}});}
   public void deliveryComplete(IMqttDeliveryToken token){}
   public void messageArrived(String topic,MqttMessage message){
    callbackQueue.execute(()->{synchronized(RemoteHub.this){
     String value=new String(message.getPayload(),java.nio.charset.StandardCharsets.UTF_8);
     if(topic.equals(base+"/availability")){
      if("offline".equals(value)){heartbeat=0;states.clear();seen.clear();}
      else if("online".equals(value)&&!message.isRetained())heartbeat=now();
     }else if(topic.startsWith(base+"/state/")&&!message.isRetained()){
      String id=topic.substring((base+"/state/").length());
      if(id.matches("[A-Za-z0-9-]{1,32}")&&(value.equals("0")||value.equals("1")||value.equals("offline"))){states.put(id,value);seen.put(id,now());}
     }
    }});
   }
  });
  MqttConnectOptions options=new MqttConnectOptions();
  options.setUserName(username);options.setPassword(password.toCharArray());
  options.setCleanSession(true);options.setConnectionTimeout(5);options.setKeepAliveInterval(20);
  options.setHttpsHostnameVerificationEnabled(true);
  client.connect(options);
  client.subscribe(new String[]{base+"/availability",base+"/state/+"},new int[]{1,0});
 }
 synchronized boolean connected(){return client!=null&&client.isConnected();}
 synchronized boolean online(){return client!=null&&client.isConnected()&&heartbeat>0&&now()-heartbeat<40000;}
 synchronized JSONArray snapshot() throws JSONException {
  JSONArray result=new JSONArray();
  if(!online())return result;
  for(Map.Entry<String,String> entry:states.entrySet()){
   String id=entry.getKey(),value=entry.getValue();
   result.put(new JSONObject().put("id",id).put("state","1".equals(value)).put("online",!"offline".equals(value)&&now()-seen.get(id)<40000).put("pending",false));
  }
  return result;
 }
 synchronized void control(String id,String state) throws MqttException {
  if(!online()||!id.matches("[A-Za-z0-9-]{1,32}")||!state.matches("[01]")||!states.containsKey(id)||"offline".equals(states.get(id))||now()-seen.get(id)>=40000)throw new IllegalStateException("Remote relay unavailable");
  client.publish(base+"/control/"+id,state.getBytes(java.nio.charset.StandardCharsets.UTF_8),1,false);
 }
 public synchronized void close(){
  heartbeat=0;states.clear();seen.clear();
  if(client!=null){try{client.disconnectForcibly(0,0);}catch(Exception ignored){}try{client.close();}catch(Exception ignored){}client=null;}
 }
}
