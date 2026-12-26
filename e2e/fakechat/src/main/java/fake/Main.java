package fake;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** A blank screen. Everything else happens through the Cmd broadcast receiver. */
public class Main extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView t = new TextView(this);
        t.setText("fake chat");
        setContentView(t);
    }
}
