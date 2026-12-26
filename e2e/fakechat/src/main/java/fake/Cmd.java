package fake;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Posts a messaging notification that looks like WhatsApp's, and collects the replies Sentry sends
 * through its quick-reply button.
 */
public class Cmd extends BroadcastReceiver {

    private static final String CHANNEL = "fake_chat";

    @Override
    public void onReceive(Context context, Intent intent) {
        if ("fake.sent".equals(intent.getAction())) {
            Bundle results = RemoteInput.getResultsFromIntent(intent);
            String text = results == null ? "" : String.valueOf(results.getCharSequence("reply_text"));
            log(context, "SENT: " + text);
            return;
        }

        int id = intent.getIntExtra("id", 1);
        String chat = intent.getStringExtra("chat");
        String sender = intent.getStringExtra("sender");
        String text = intent.getStringExtra("text");
        String own = intent.getStringExtra("own");
        // The harness reads this back: proof of exactly what the fake chat asked for.
        write(context, "received.txt", (chat == null ? "" : chat) + " | " + (text == null ? "" : text));

        List<Object[]> messages = new ArrayList<>();
        messages.add(new Object[]{sender == null ? chat : sender, text, System.currentTimeMillis()});
        if (own != null && !own.isEmpty()) {
            messages.add(new Object[]{"You", own, System.currentTimeMillis()});
        }
        post(context, id, chat, messages);
    }

    private void post(Context context, int id, String chat, List<Object[]> messages) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Fake chat", NotificationManager.IMPORTANCE_DEFAULT));

        Person me = new Person.Builder().setName("You").build();
        Notification.MessagingStyle style = new Notification.MessagingStyle(me);
        // No conversation title: Sentry treats a title that differs from the chat name as a group.
        style.setGroupConversation(false);
        for (Object[] m : messages) {
            Person who = new Person.Builder().setName(String.valueOf(m[0])).build();
            style.addMessage(new Notification.MessagingStyle.Message(
                    String.valueOf(m[1]), (Long) m[2], who));
        }

        Intent sent = new Intent(context, Cmd.class).setAction("fake.sent");
        PendingIntent answer = PendingIntent.getBroadcast(
                context, id, sent,
                PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        RemoteInput input = new RemoteInput.Builder("reply_text").setLabel("Reply").build();
        Notification.Action reply = new Notification.Action.Builder(
                Icon.createWithResource(context, android.R.drawable.ic_menu_send), "Reply", answer)
                .addRemoteInput(input)
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                .setAllowGeneratedReplies(true)
                .build();

        Notification n = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setStyle(style)
                .setContentTitle(chat)
                .setWhen(System.currentTimeMillis())
                .addAction(reply)
                .build();

        nm.notify(id, n);
    }

    private void log(Context context, String line) {
        write(context, "replies.txt", line);
    }

    private void write(Context context, String name, String line) {
        try {
            java.io.FileOutputStream out = context.openFileOutput(name, Context.MODE_APPEND);
            out.write((line + "\n").getBytes());
            out.close();
        } catch (Exception ignored) {
        }
    }
}
