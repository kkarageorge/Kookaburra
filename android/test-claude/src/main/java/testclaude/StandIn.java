package testclaude;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shows the button wording that core/ClaudeScreen.kt looks for: home, a project's page, voice mode, and the paused banner. */
public class StandIn extends Activity {
  private LinearLayout page;

  @Override protected void onCreate(Bundle b) { super.onCreate(b); page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setGravity(Gravity.TOP); page.setPadding(20, 40, 20, 200); page.setFocusableInTouchMode(true); setContentView(page); go(getIntent()); }
  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); go(i); }

  private void go(Intent i) {
    if (i.hasExtra("status")) { page.addView(label(i.getStringExtra("status")), 0); Log.i("StandIn", "status " + i.getStringExtra("status")); return; }
    if (i.getBooleanExtra("banner", false)) { voice(true); return; }
    String link = i.getDataString();
    if (link == null && page.getChildCount() > 0) return; // brought to the front again
    Log.i("StandIn", "opened " + (link == null ? "app" : link));
    page.removeAllViews();
    if (link != null && link.contains("project")) {
      // a title bar: ClaudeScreen only trusts a project name in the top sixth of the screen
      LinearLayout bar = new LinearLayout(this); bar.addView(label("Test Project")); bar.addView(button("Open overview", () -> { })); page.addView(bar);
      space(); page.addView(button("Voice Mode", () -> voice(false)));
    } else {
      page.addView(label("Incognito chat")); space();
      EditText box = new EditText(this); box.setContentDescription("Ask Claude"); page.addView(box);
      Button talk = button("Talk with Claude", () -> voice(false)), send = button("Send message", () -> sent(box.getText().toString()));
      send.setVisibility(View.GONE); page.addView(talk); page.addView(send);
      box.addTextChangedListener(new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
        @Override public void onTextChanged(CharSequence s, int a, int b, int c) { talk.setVisibility(s.length() > 0 ? View.GONE : View.VISIBLE); send.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE); }
        @Override public void afterTextChanged(Editable s) { }
      });
    }
  }

  private void sent(String text) {
    Log.i("StandIn", "sent " + text);
    page.removeAllViews(); page.addView(label(text));
    page.postDelayed(() -> { page.addView(label("Ready")); page.addView(button("Copy message", () -> Log.i("StandIn", "WRONG copy"))); space(); page.addView(button("Voice Mode", () -> voice(false))); }, 1500);
  }

  private void voice(boolean paused) {
    Log.i("StandIn", paused ? "voice paused" : "voice on");
    page.removeAllViews();
    if (paused) {
      LinearLayout card = new LinearLayout(this);
      Button t = button("Paused while another app is using audio. Tap to resume", () -> { Log.i("StandIn", "resumed"); voice(false); });
      card.addView(t, new LinearLayout.LayoutParams(0, -2, 1)); card.addView(button("Dismiss", () -> Log.i("StandIn", "WRONG dismiss")));
      page.addView(card);
    }
    space();
    page.addView(button("Audio output", () -> Log.i("StandIn", "WRONG audio output")));
    page.addView(button("Mute Claude", () -> Log.i("StandIn", "WRONG mute")));
    page.addView(button("Stop", () -> { Log.i("StandIn", "voice off"); page.removeAllViews(); page.addView(label("Incognito chat")); space(); page.addView(label("Ask Claude")); page.addView(button("Talk with Claude", () -> voice(false))); }));
  }

  private void space() { page.addView(new TextView(this), new LinearLayout.LayoutParams(-1, 0, 1)); }
  private TextView label(String s) { TextView t = new TextView(this); t.setText(s); t.setContentDescription(s); return t; }
  private Button button(String s, Runnable r) { Button b = new Button(this); b.setAllCaps(false); b.setText(s); b.setContentDescription(s); b.setOnClickListener(v -> r.run()); return b; }
}
