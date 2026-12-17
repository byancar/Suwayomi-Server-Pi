import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.regex.Pattern;

// Java 21. The input must be an offline H2 snapshot. Only temporary copies are opened.
public class LibraryPlans {
    static String[] indexes = {
        "CATEGORYMANGA(user_id,manga,category)",
        "MANGAUSER(user_id,in_library,in_library_at,manga)",
        "MANGA(title,id)",
        "CHAPTER(manga,source_order,id)",
        "CHAPTERUSER(user_id,chapter)"
    };
    static String[] queries = {
        "SELECT manga,category FROM categorymanga WHERE user_id=? AND manga IN (%s)",
        "SELECT manga FROM mangauser WHERE user_id=? AND in_library=true ORDER BY in_library_at,manga LIMIT 50",
        "SELECT m.id FROM manga m JOIN mangauser u ON u.manga=m.id WHERE u.user_id=? AND u.in_library=true ORDER BY m.title,m.id LIMIT 50",
        "SELECT (SELECT id FROM chapter WHERE manga=m.id ORDER BY source_order,id LIMIT 1) FROM manga m WHERE id IN (%s)",
        "SELECT c.manga,count(*),sum(case when u.read then 0 else 1 end) FROM chapter c LEFT JOIN chapteruser u ON u.chapter=c.id AND u.user_id=? WHERE c.manga IN (%s) GROUP BY c.manga"
    };
    static long run(Connection db, String sql, int user, boolean explain) throws Exception {
        try (var s = db.prepareStatement((explain ? "EXPLAIN ANALYZE " : "") + sql)) {
            if (sql.contains("?")) s.setInt(1,user);
            long start = System.nanoTime();
            try (var r = s.executeQuery()) {
                while (r.next()) if (explain) {
                    String plan = r.getString(1);
                    var parts = Pattern.compile("(?i)scanCount: [0-9]+|PUBLIC[.][A-Z0-9_]+:|index sorted|tableScan").matcher(plan);
                    while (parts.find()) System.out.print(parts.group()+" ");
                    System.out.print("order="+plan.contains("ORDER BY")+" ");
                }
            }
            return System.nanoTime()-start;
        }
    }
    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("library-plans");
        Path file = tmp.resolve("bench.mv.db");
        try {
            for (int i=0;i<indexes.length;i++) for (int variant=0;variant<2;variant++) {
                Files.copy(Path.of(args[0]),file);
                try (var db = DriverManager.getConnection("jdbc:h2:"+tmp.resolve("bench")+";IFEXISTS=TRUE");
                     var st = db.createStatement()) {
                    st.execute("SET OPTIMIZE_REUSE_RESULTS FALSE");
                    st.execute("CREATE INDEX IF NOT EXISTS mangauser_user_library_manga ON mangauser(user_id,in_library,manga)");
                    st.execute("CREATE INDEX IF NOT EXISTS chapter_manga_number_order ON chapter(manga,chapter_number DESC,source_order DESC,id)");
                    if (i==0 && variant==0) {
                        try (var r=st.executeQuery("SELECT index_name,listagg(column_name,',') within group(order by ordinal_position) FROM information_schema.index_columns WHERE table_name IN ('CATEGORYMANGA','MANGA','MANGAUSER','CHAPTER','CHAPTERUSER') GROUP BY index_name")) {
                            while(r.next()) System.out.println(r.getString(1)+" "+r.getString(2));
                        }
                    }
                    st.execute("CHECKPOINT SYNC");
                    long initial=Files.size(file);
                    if (variant==1) st.execute("CREATE INDEX probe_idx ON "+indexes[i]);
                    int user;
                    try(var r=st.executeQuery("SELECT user_id FROM mangauser WHERE in_library=true GROUP BY user_id ORDER BY count(*) DESC LIMIT 1")) {
                        if(!r.next()) throw new IllegalStateException("empty library");
                        user=r.getInt(1);
                    }
                    var ids=new StringJoiner(",");
                    try(var r=st.executeQuery("SELECT manga FROM mangauser WHERE in_library=true AND user_id="+user)){
                        while(r.next()) ids.add(Integer.toString(r.getInt(1)));
                    }
                    String sql=queries[i].formatted(ids);
                    System.out.print(indexes[i]+" variant="+variant+" ");
                    run(db,sql,user,true);
                    long[] times=new long[21];
                    for(int j=0;j<26;j++) {
                        long t=run(db,sql,user,false);
                        if(j>=5) times[j-5]=t;
                    }
                    Arrays.sort(times);
                    st.execute("CHECKPOINT SYNC");
                    long bytes=Files.size(file);
                    var columns=indexes[i].replace(")","").split("[(,]");
                    String table=columns[0];
                    String assignment=switch(i) {
                        case 1 -> "in_library_at=in_library_at+1";
                        case 2 -> "title=left(title,510)||'x'";
                        case 3 -> "source_order=source_order+1";
                        default -> columns[1]+"="+columns[1];
                    };
                    db.setAutoCommit(false);
                    long start=System.nanoTime();
                    int rows=st.executeUpdate("UPDATE "+table+" SET "+assignment+" FETCH FIRST 500 ROWS ONLY");
                    db.rollback();
                    System.out.println("medianUs="+times[10]/1000+" p95Us="+times[19]/1000+" bytes="+bytes+" growth="+(bytes-initial)+" rollbackRows="+rows+" writeUs="+(System.nanoTime()-start)/1000);
                }
                Files.delete(file);
            }
        } finally {
            Files.deleteIfExists(file);
            if (!Files.exists(tmp.resolve("bench.trace.db"))) Files.deleteIfExists(tmp);
        }
    }
}
