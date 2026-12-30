package io.github.kkarageorge.talk;

import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

/** Sends the conversation so far to the Edge Function claude-talk and hands back Claude's answer a sentence at a time. */
final class TalkApi {
  static class Chat {
    final String id = "car-" + System.currentTimeMillis();
    private final JSONArray turns = new JSONArray();
    synchronized void add(String who, String text) { try { turns.put(new JSONObject().put("who", who).put("text", text)); } catch (Exception ignored) { } }
    synchronized String body() throws Exception { return new JSONObject().put("session", id).put("turns", turns).toString(); }
  }
  interface Out { boolean wanted(); void say(String s); void looking(); void done(String problem); }

  static void ask(Context c, Chat chat, boolean test, Out out) {
    StringBuilder answer = new StringBuilder();
    String problem = null;
    HttpURLConnection h = null;
    try {
      BufferedReader in;
      if (test) in = new BufferedReader(new java.io.StringReader("{\"status\":\"looking\"}\n{\"say\":\"You have two things on.\"}\n{\"say\":\"Coffee is first.\"}\n{\"done\":true}\n"));
      else {
        h = (HttpURLConnection) new URL(Api.URL_BASE + "/functions/v1/claude-talk").openConnection();
        h.setRequestMethod("POST"); h.setConnectTimeout(15000); h.setReadTimeout(60000); h.setDoOutput(true);
        h.setRequestProperty("apikey", Api.KEY);
        h.setRequestProperty("Authorization", "Bearer " + Api.token(c));
        h.setRequestProperty("Content-Type", "application/json");
        h.setRequestProperty("Accept-Encoding", "identity"); // compressed answers arrive in one lump, not as Claude speaks
        try (OutputStream o = h.getOutputStream()) { o.write(chat.body().getBytes("UTF-8")); }
        int code = h.getResponseCode();
        if (code == 401) { Api.forget(c); throw new Api.SignedOut(Api.NEEDED); }
        if (code == 403) { Api.forget(c); throw new Api.SignedOut("That account can't see your board. When you're parked, open the app and sign in with your Petrelis account."); }
        if (code != 200) throw new Exception("HTTP " + code);
        in = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"));
      }
      String line; boolean finished = false;
      while ((line = in.readLine()) != null) {
        if (!out.wanted()) break; // muted, on hold or hung up: what was said so far still counts
        if (line.trim().isEmpty()) continue;
        JSONObject j = new JSONObject(line);
        if (j.has("say")) { String s = j.getString("say"); answer.append(answer.length() > 0 ? " " : "").append(s); out.say(s); }
        else if (j.has("status")) out.looking();
        else if (j.has("error")) { problem = j.getString("error"); finished = true; }
        else if (j.has("done")) finished = true;
      }
      if (!finished && out.wanted()) problem = "I lost the connection there. Ask me again.";
    } catch (Api.SignedOut e) { problem = e.getMessage(); }
    catch (Exception e) { android.util.Log.w(TalkService.TAG, "ask failed: " + e); problem = "I couldn't get through just now. The phone may have no signal. Try again in a moment."; }
    finally { if (h != null) h.disconnect(); }
    if (answer.length() > 0) chat.add("claude", answer.toString());
    out.done(problem);
  }
}
