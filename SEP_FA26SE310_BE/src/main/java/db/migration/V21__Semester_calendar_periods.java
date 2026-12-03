package db.migration;

import org.flywaydb.core.api.migration.*;
import java.time.LocalDate;
import java.util.ArrayList;

public class V21__Semester_calendar_periods extends BaseJavaMigration {
    @Override public void migrate(Context context)throws Exception {
        var connection=context.getConnection();
        try(var statement=connection.createStatement()) {
            statement.execute("""
                CREATE TABLE semester_calendar_period (
                    semester_id BIGINT NOT NULL REFERENCES semester(id),
                    phase VARCHAR(30) NOT NULL CHECK (phase IN ('FIRST_12_WEEKS','PAIRED_SLOTS')),
                    start_date DATE NOT NULL,
                    end_date DATE NOT NULL,
                    PRIMARY KEY (semester_id,phase),
                    CHECK (start_date<=end_date)
                )
                """);
        }
        record Term(long id,LocalDate start,LocalDate end) {}
        var terms=new ArrayList<Term>();
        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT id,start_date,end_date FROM semester")) {
            while(rows.next())terms.add(new Term(rows.getLong(1),rows.getObject(2,LocalDate.class),rows.getObject(3,LocalDate.class)));
        }
        try(var insert=connection.prepareStatement("INSERT INTO semester_calendar_period(semester_id,phase,start_date,end_date) VALUES (?,?,?,?)")) {
            for(var term:terms) {
                var split=term.start().plusDays(84);
                insert.setLong(1,term.id());insert.setString(2,"FIRST_12_WEEKS");insert.setObject(3,term.start());
                insert.setObject(4,split.isAfter(term.end())?term.end():split.minusDays(1));insert.executeUpdate();
                if(!split.isAfter(term.end())) {
                    insert.setString(2,"PAIRED_SLOTS");insert.setObject(3,split);insert.setObject(4,term.end());insert.executeUpdate();
                }
            }
        }
    }
}
