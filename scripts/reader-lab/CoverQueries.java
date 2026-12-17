import java.sql.*;
import java.util.*;

// Run only on a stopped replica. No query arguments or titles are logged.
public class CoverQueries {
    public static void main(String[] args) throws Exception {
        String[] sql = {
            "SELECT * FROM mangauser WHERE manga=? AND in_library=true LIMIT 1",
            "SELECT \"SOURCE\",thumbnail_url_last_fetched FROM manga WHERE id=? LIMIT 1"
        };
        try (Connection db = DriverManager.getConnection("jdbc:h2:/data/database;IFEXISTS=TRUE;ACCESS_MODE_DATA=r")) {
            List<Integer> ids = new ArrayList<>();
            try (Statement st = db.createStatement()) {
                st.execute("SET OPTIMIZE_REUSE_RESULTS FALSE");
                try (ResultSet r = st.executeQuery("SELECT DISTINCT manga FROM mangauser WHERE in_library ORDER BY manga LIMIT 120")) {
                    while (r.next()) ids.add(r.getInt(1));
                }
            }
            if (ids.isEmpty()) throw new IllegalStateException("Empty fixture");
            for (int i=0; i<sql.length; i++) {
                try (PreparedStatement stmt = db.prepareStatement(sql[i])) {
                    List<Long> times = new ArrayList<>();
                    for (int round=0; round<6; round++) {
                        for (int id : ids) {
                            long start = System.nanoTime();
                            stmt.setInt(1,id);
                            try (ResultSet r = stmt.executeQuery()) {
                                if (!r.next()) throw new IllegalStateException("Missing record");
                                r.getObject(1);
                            }
                            if (round>0) times.add(System.nanoTime()-start);
                        }
                    }
                    Collections.sort(times);
                    System.out.printf(Locale.ROOT, "query=%d n=%d median_us=%.1f p95_us=%.1f%n",
                        i+1,times.size(),times.get(times.size()/2)/1000.,times.get((int)Math.ceil(times.size()*.95)-1)/1000.);
                }
            }
        }
    }
}
