package vn.nhom05.smartstore.common;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

/** Hàm đọc cột dùng chung cho các repository. */
public final class Rows {
    private Rows() {}

    /** Cột timestamptz thành Instant; NULL giữ nguyên là null. */
    public static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
