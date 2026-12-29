package io.github.kkarageorge.kookaburra;

/** Made-up sample data for the emulator check only. */
final class SelfTest {
  static final String BRIEFING = "{\"title\":\"Test day\",\"summary\":\"You're seeing a friend at 9:30 AM.\",\"agenda\":[{\"start\":\"09:30\",\"end\":\"10:30\",\"title\":\"Coffee\",\"where\":\"Cafe\"}],"
      + "\"week\":[{\"day\":\"Wed 30 Dec\",\"time\":\"6 PM\",\"title\":\"Basketball\",\"where\":\"Stadium\"}],\"work\":[],"
      + "\"admin\":[{\"id\":\"a1\",\"do\":true,\"tag\":\"Decide\",\"t\":\"Approve the reply\",\"d\":\"Detail\"},{\"id\":\"a2\",\"do\":true,\"t\":\"Pay the $69 bill by Wed 13 Jan\"},{\"id\":\"a3\",\"do\":true,\"t\":\"Already ticked\"}],"
      + "\"social\":[{\"id\":\"s1\",\"do\":true,\"t\":\"Vote on the plan https://example.com/x\"},null,{\"id\":\"s2\"}]}";
  static final String PRIORITIES = "{\"items\":[{\"rank\":1,\"t\":\"Laptop on at 6 PM\",\"why\":\"Price cuts need your yes\",\"itemId\":\"p1\"},{\"rank\":2,\"t\":\"Answer the question\",\"why\":\"Open since 5 Dec\"}]}";
  static final String DONE = "{\"a3\":{\"done\":true}}";
  static final String STATS = "{\"adrev\":{\"title\":\"Ad Revenue overnight\",\"lines\":[{\"label\":\"Followers\",\"value\":\"722\",\"change\":\"+36\"}],\"items\":[{\"t\":\"Top video did well\"}]},"
      + "\"numbat\":{\"title\":\"household\",\"date\":\"2030-01-01\",\"lines\":[{\"label\":\"x\",\"value\":\"1\"}]},\"old\":{\"title\":\"Old card\",\"date\":\"2020-01-01\"}}";
}
