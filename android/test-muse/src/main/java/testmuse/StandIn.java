package testmuse;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A chat with a phone icon at the top right, and a call screen that hangs up. The real app's wording isn't known. */
public class StandIn extends Activity {
  private LinearLayout page;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setPadding(20, 80, 20, 200);
    setContentView(page); Log.i("StandIn", "muse opened"); chat();
  }

  private void chat() {
    page.removeAllViews();
    LinearLayout bar = new LinearLayout(this);
    bar.addView(icon("Open menu", () -> Log.i("StandIn", "WRONG menu")));
    TextView t = new TextView(this); t.setText("Muse"); bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
    bar.addView(icon("Start voice call", this::call)); page.addView(bar);
    space();
    TextView m = new TextView(this); m.setText("Call Muse"); m.setOnClickListener(v -> Log.i("StandIn", "WRONG message")); page.addView(m);
    page.addView(icon("Microphone", () -> Log.i("StandIn", "WRONG dictation")));
  }

  private void call() {
    Log.i("StandIn", "muse call on");
    page.removeAllViews(); space();
    page.addView(icon("Mute", () -> Log.i("StandIn", "WRONG mute")));
    page.addView(icon("End call", () -> { Log.i("StandIn", "muse call off"); chat(); }));
  }

  private void space() { page.addView(new TextView(this), new LinearLayout.LayoutParams(-1, 0, 1)); }
  private ImageButton icon(String s, Runnable r) { ImageButton b = new ImageButton(this); b.setImageResource(android.R.drawable.ic_menu_call); b.setContentDescription(s); b.setOnClickListener(v -> r.run()); return b; }
}
