package io.github.kkarageorge.talk;

/** javac -d out app/src/main/java/io/github/kkarageorge/talk/Links.java test/LinksTest.java && java -cp out io.github.kkarageorge.talk.LinksTest */
public class LinksTest {
  static int bad;
  static void is(String text, String id, int start) {
    Links l = Links.find(text); String got = l == null ? null : l.id; int s = l == null ? 0 : l.start;
    if (!java.util.Objects.equals(id, got) || s != start) { bad++; System.out.println("FAILED: " + text + " gave " + got + " at " + s); }
  }
  public static void main(String[] a) {
    String v = "aqz-KE-bpKQ";
    is("https://youtu.be/" + v + "?si=AbCdEf", v, 0);
    is("https://youtu.be/" + v + "?si=AbC&t=83", v, 83);
    is("https://www.youtube.com/watch?v=" + v, v, 0);
    is("https://m.youtube.com/watch?app=desktop&v=" + v + "&t=1h2m3s", v, 3723);
    is("https://youtube.com/shorts/" + v + "?feature=share", v, 0);
    is("https://www.youtube.com/live/" + v + "?si=x", v, 0);
    is("https://music.youtube.com/watch?v=" + v + "&list=RD1", v, 0);
    is("Watch this: https://youtu.be/" + v + " it's good", v, 0);
    is("youtu.be/" + v, v, 0);
    is("https://youtu.be/" + v + "?t=99999999999", v, 0);
    is("https://www.youtube.com/playlist?list=PL1234567890", null, 0);
    is("https://www.youtube.com/@somebody", null, 0);
    is("https://notyoutube.com/watch?v=" + v, null, 0);
    is("https://example.com/watch?v=" + v, null, 0);
    is("https://youtu.be/tooshort", null, 0);
    is("", null, 0); is(null, null, 0);
    if (bad > 0) System.exit(1);
    System.out.println("Links check passed");
  }
}
