package fake;
import android.app.*; import android.content.*; import android.os.*; import android.util.Log; import java.util.*;
public class Cmd extends BroadcastReceiver {
  static class M { String s,t; long at; M(String s,String t,long at){this.s=s;this.t=t;this.at=at;} }
  static final Map<String,List<M>> chats=new HashMap<>();
  public void onReceive(Context c, Intent i){
    String chat=i.getStringExtra("chat"), op=i.getStringExtra("op"); boolean group=i.getBooleanExtra("group",false);
    NotificationManager nm=c.getSystemService(NotificationManager.class);
    nm.createNotificationChannel(new NotificationChannel("m","m",3));
    int id=chat.hashCode()&0xffff;
    if("open".equals(op)){ nm.cancel(id); chats.remove(chat); return; }
    List<M> l=chats.computeIfAbsent(chat,k->new ArrayList<>());
    Bundle r=RemoteInput.getResultsFromIntent(i);
    if(r!=null){ String t=String.valueOf(r.getCharSequence("k")); Log.i("FAKECHAT","REPLY|"+c.getPackageName()+"|"+chat+"|"+t); l.add(new M(c.getPackageName().contains("instagram")?"aftab.01":null,t,System.currentTimeMillis())); }
    else if("me".equals(op)) l.add(new M(null,i.getStringExtra("text"),System.currentTimeMillis()));
    else if(!"repost".equals(op)) for(String t:i.getStringExtra("text").split("~~")) l.add(new M(i.getStringExtra("sender")==null?chat:i.getStringExtra("sender"),t,System.currentTimeMillis()+l.size()));
    Notification.MessagingStyle st=new Notification.MessagingStyle("Aftab");
    boolean ig=c.getPackageName().contains("instagram"); if(ig&&!group&&!i.getBooleanExtra("plain",false)) st.setConversationTitle("aftab.01");
    if(group) st.setConversationTitle(chat);
    if(Build.VERSION.SDK_INT>=28) st.setGroupConversation(group);
    for(M m:l) st.addMessage(m.t,m.at,m.s);
    Intent ri=new Intent(c,Cmd.class).putExtra("chat",chat).putExtra("group",group).putExtra("plain",i.getBooleanExtra("plain",false)).setAction("r"+id);
    PendingIntent pi=PendingIntent.getBroadcast(c,id,ri,PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0));
    Notification.Action a=new Notification.Action.Builder(null,"Reply",pi).addRemoteInput(new RemoteInput.Builder("k").build()).build();
    nm.notify(id,new Notification.Builder(c,"m").setSmallIcon(android.R.drawable.ic_dialog_email).setStyle(st).addAction(a).build());
  }
}
