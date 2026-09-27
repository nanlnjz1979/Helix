package com.helix.quant.entitlement;

import com.helix.quant.strategy.PageInfo;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

@Repository
public class JdbcPointsLedgerQueryRepository implements PointsLedgerQueryRepository {
    private final JdbcOperations jdbc;

    public JdbcPointsLedgerQueryRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public PointsLedgerPage findPage(String userId, String cursor, int pageSize) {
        Cursor decoded = cursor == null ? null : Cursor.decode(cursor);
        StringBuilder sql = new StringBuilder(
                "SELECT e.id, e.entry_type, e.amount, e.available_delta, e.held_delta, e.created_at "
                        + "FROM points_ledger_entries e JOIN points_accounts a ON a.id = e.account_id "
                        + "WHERE a.user_id = ?");
        List<Object> args = new ArrayList<>(List.of(userId));
        if (decoded != null) {
            sql.append(" AND (e.created_at, e.id) < (?, ?)");
            args.add(decoded.createdAt());
            args.add(decoded.id());
        }
        sql.append(" ORDER BY e.created_at DESC, e.id DESC LIMIT ?");
        args.add(pageSize + 1);

        List<PointsLedgerEntry> rows = jdbc.query(sql.toString(), this::mapOne, args.toArray());
        boolean hasNext = rows.size() > pageSize;
        List<PointsLedgerEntry> items = hasNext ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasNext ? Cursor.encode(items.get(items.size() - 1)) : null;
        return new PointsLedgerPage(items, new PageInfo(nextCursor, hasNext, pageSize, items.size()));
    }

    private PointsLedgerEntry mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new PointsLedgerEntry(
                rs.getString("id"),
                rs.getString("entry_type"),
                decimal(rs, "amount"),
                decimal(rs, "available_delta"),
                decimal(rs, "held_delta"),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private String decimal(ResultSet rs, String column) throws SQLException {
        var value = rs.getBigDecimal(column);
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    private record Cursor(OffsetDateTime createdAt, String id) {
        static String encode(PointsLedgerEntry item) {
            String value = item.createdAt() + "|" + item.id();
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(value.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String value) {
            try {
                String decoded = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
                int split = decoded.indexOf('|');
                if (split <= 0 || split == decoded.length() - 1) throw new IllegalArgumentException();
                return new Cursor(OffsetDateTime.parse(decoded.substring(0, split)), decoded.substring(split + 1));
            } catch (RuntimeException exception) {
                throw new PointsLedgerValidationException("积分流水分页 cursor 不合法");
            }
        }
    }
}
