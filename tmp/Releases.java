import java.net.*; import java.util.*;
/** The same calls as HttpDownloads of the app, against GitHub Releases. */
public class Releases {
    static HttpURLConnection open(String url, String etag, String range) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "Guppy"); c.setRequestProperty("Accept-Encoding", "identity");
        if (etag != null) c.setRequestProperty("If-None-Match", etag);
        if (range != null) c.setRequestProperty("Range", range);
        return c;
    }
    public static void main(String[] a) throws Exception {
        for (String url : a) {
            HttpURLConnection c = open(url, null, null); int code = c.getResponseCode(); String tag = c.getHeaderField("ETag");
            System.out.println(url + "\n  " + code + " from " + c.getURL().getHost() + " length " + c.getContentLengthLong() + " etag " + tag + " type " + c.getContentType()); c.disconnect();
            c = open(url, tag, null); System.out.println("  with the etag: " + c.getResponseCode()); c.disconnect();
            c = open(url, null, "bytes=-65536"); System.out.println("  end of the file: " + c.getResponseCode() + " " + c.getHeaderField("Content-Range")); c.disconnect();
            Map<Integer, Integer> seen = new TreeMap<>(); long t = System.currentTimeMillis();
            for (int i = 0; i < 90; i++) { c = open(url, tag, null); seen.merge(c.getResponseCode(), 1, Integer::sum); c.disconnect(); }
            System.out.println("  90 times in a row: " + seen + " in " + (System.currentTimeMillis() - t) + " ms");
        }
    }
}
