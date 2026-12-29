package io.github.kkarageorge.kookaburra;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Phone restarted or the app updated: set the morning alarm again. Does nothing else, whoever sends it. */
public class Boot extends BroadcastReceiver {
  @Override public void onReceive(Context c, Intent i) {
    String a = i.getAction();
    if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) Morning.schedule(c);
  }
}
