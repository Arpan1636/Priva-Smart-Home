package com.priva.home;
import android.app.*;
import android.content.*;
import android.os.*;
public final class RemoteService extends Service {
 static final RemoteHub remote=new RemoteHub();
 static volatile String id="", user="", pass="";
 private final java.util.concurrent.ScheduledExecutorService worker=java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
 public IBinder onBind(Intent i){return null;}
 public void onCreate(){super.onCreate();
 NotificationManager nm=getSystemService(NotificationManager.class);
 nm.createNotificationChannel(new NotificationChannel("remote","Remote connection",NotificationManager.IMPORTANCE_LOW));
 PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
 startForeground(17,new Notification.Builder(this,"remote").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("PRIVA HOME").setContentText("Remote connection enabled").setContentIntent(open).setOngoing(true).build());
 worker.scheduleWithFixedDelay(()->{synchronized(remote){try{if(!id.isEmpty()&&!remote.connected())remote.connect(id,user,pass);}catch(Exception e){android.util.Log.w("PrivaRemote","Reconnect failed",e);}}},5,10,java.util.concurrent.TimeUnit.SECONDS);
 }
 public int onStartCommand(Intent i,int flags,int startId){return START_NOT_STICKY;}
 public void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
