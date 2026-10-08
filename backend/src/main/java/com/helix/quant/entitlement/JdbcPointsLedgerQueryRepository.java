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

/**
 * {@link PointsLedgerQueryRepository} 的 JDBC 实现：积分流水分页查询。
 *
 * <p>采用基于 (created_at, id) 的游标分页（keyset），按时间与 id 倒序，避免深分页 OFFSET 开销。
 * 游标为 Base64(URL-safe) 编码的「createdAt|id」，非法游标抛 {@link PointsLedgerValidationException}。
 * 每次多取一条（pageSize+1）用于判定是否还有下一页。</p>
 */
@Repository
public class JdbcPointsLedgerQueryRepository implements PointsLedgerQueryRepository {
    private final JdbcOperations jdbc;

    public JdbcPointsLedgerQueryRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public PointsLedgerPage findPage(String userId, String cursor, int pageSize) {
        // cursor 为 null 表示取第一页
        Cursor decoded = cursor == null ? null : Cursor.decode(cursor);
        StringBuilder sql = new StringBuilder(
                "SELECT e.id, e.entry_type, e.amount, e.available_delta, e.held_delta, e.created_at "
                        + "FROM points_ledger_entries e JOIN points_accounts a ON a.id = e.account_id "
                        + "WHERE a.user_id = ?");
        List<Object> args = new ArrayList<>(List.of(userId));
        if (decoded != null) {
            // keyset 分页：元组比较 (created_at, id) < (游标时间, 游标 id)
            sql.append(" AND (e.created_at, e.id) < (?, ?)");
            args.add(decoded.createdAt());
            args.add(decoded.id());
        }
        sql.append(" ORDER BY e.created_at DESC, e.id DESC LIMIT ?");
        // 多取一条用于判断是否还有下一页
        args.add(pageSize + 1);

        List<PointsLedgerEntry> rows = jdbc.query(sql.toString(), this::mapOne, args.toArray());
        boolean hasNext = rows.size() > pageSize;
        List<PointsLedgerEntry> items = hasNext ? rows.subList(0, pageSize) : rows;
        // 下一页游标取本页最后一条（时间 + id）
        String nextCursor = hasNext ? Cursor.encode(items.get(items.size() - 1)) : null;
        return new PointsLedgerPage(items, new PageInfo(nextCursor, hasNext, pageSize, items.size()));
    }

    /** 映射单条流水；金额列以去尾零的普通字符串输出，避免科学计数法。 */
    private PointsLedgerEntry mapOne(ResultSet rs, int rowNum) throws SQLException {
        return new PointsLedgerEntry(
                rs.getString("id"),
                rs.getString("entry_type"),
                decimal(rs, "amount"),
                decimal(rs, "available_delta"),
                decimal(rs, "held_delta"),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    /** 金额列转字符串：null 保留为 null，否则去尾零并用普通十进制输出。 */
    private String decimal(ResultSet rs, String column) throws SQLException {
        var value = rs.getBigDecimal(column);
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    /** 分页游标：编码「创建时间|流水 id」，两者共同构成稳定排序键。 */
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
