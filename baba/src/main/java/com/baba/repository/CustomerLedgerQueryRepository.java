package com.baba.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

@Repository
public class CustomerLedgerQueryRepository {
    private static final String PURCHASE = "i.direction = 'PURCHASE' " +
            "and ASCII(SUBSTRING(i.invoice_number, 1, 1)) = 80 " +
            "and ASCII(SUBSTRING(i.invoice_number, 2, 1)) = 85 " +
            "and ASCII(SUBSTRING(i.invoice_number, 3, 1)) = 82 " +
            "and ASCII(SUBSTRING(i.invoice_number, 4, 1)) = 45";

    private static final String EVENTS = """
            with events as (
              select case when (""" + PURCHASE + """
              ) then 'PURCHASE' else 'INVOICE' end as kind,
                i.id, i.invoice_number as reference, i.created_at as occurred_at,
                cast(i.created_at as date) as event_date, cast(i.created_at as time(6)) as event_time,
                0 as sort_kind,
                case when (""" + PURCHASE + """
              ) then 0 else i.total end as debit,
                case when (""" + PURCHASE + """
              ) then i.total else 0 end as credit,
                cast(null as char) as payment_method, cast(null as char) as transaction_type,
                i.notes, """ + dateText("i.created_at") + """
                 as occurred_text
              from invoices i where i.customer_id = :customerId and i.status = 'CONFIRMED'
              union all
              select 'TRANSACTION', t.id, t.reference, t.created_at,
                cast(t.created_at as date), cast(t.created_at as time(6)), 1,
                case when t.type in (:incoming) then 0 else t.amount end,
                case when t.type in (:incoming) then t.amount else 0 end,
                t.payment_method, t.type, t.notes,
                """ + dateText("t.created_at") + """
              from transactions t left join invoices i on i.id = t.invoice_id
              where (t.customer_id = :customerId or (t.customer_id is null and i.customer_id = :customerId))
                and (:canSeePrivate = true or i.customer_id is null or not exists (
                  select 1 from customers pc where pc.id = i.customer_id and pc.admin_only = true))
              union all
              select 'RETURN', r.id, r.operation_number, cast(r.operation_date as datetime),
                r.operation_date, cast('23:59:59.999999' as time(6)), 2,
                0, case when r.type = 'RETURN' then r.total_value else r.sold_unit_price * r.quantity end,
                cast(null as char), cast(null as char), r.notes,
                concat('', r.operation_date, 'T23:59:59.999999999')
              from stock_returns_waste r
              left join invoice_items ri on ri.id = r.invoice_item_id
              left join invoices linked_invoice on linked_invoice.id = ri.invoice_id
              where r.customer_id = :customerId
                and (:canSeePrivate = true or linked_invoice.customer_id is null or not exists (
                  select 1 from customers pc where pc.id = linked_invoice.customer_id and pc.admin_only = true))
            )
            """;
    private static final String ORDER = "event_date, event_time, sort_kind, id";

    private final NamedParameterJdbcTemplate jdbc;
    private final String totalsSql;
    private final String pageSql;

    public CustomerLedgerQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
        boolean mysql = Boolean.TRUE.equals(jdbc.getJdbcTemplate().execute(
                (ConnectionCallback<Boolean>) connection ->
                        connection.getMetaData().getDatabaseProductName().equalsIgnoreCase("MySQL")));
        String binaryType = mysql ? "binary" : "varbinary";
        String match = "(:term = '' or " +
                binaryContains("coalesce(reference, '')", binaryType) + " or " +
                binaryContains("occurred_text", binaryType) + " or " +
                binaryContains("coalesce(notes, '')", binaryType) + ")";
        totalsSql = EVENTS + "select coalesce(sum(debit - credit), 0) as balance, " +
                "coalesce(sum(case when " + match + " then 1 else 0 end), 0) as matches, " +
                "coalesce(sum(case when kind = 'PURCHASE' then credit else 0 end), 0) as purchases_total from events";
        pageSql = EVENTS +
                ", balances as (select events.*, sum(debit - credit) over (order by " + ORDER +
                " rows between unbounded preceding and current row) as balance from events), " +
                "matched as (select balances.*, row_number() over (order by event_date desc, event_time desc, " +
                "sort_kind desc, id desc) as reverse_position from balances where " + match + ") " +
                "select kind, id, reference, occurred_at, debit, credit, balance, payment_method, " +
                "transaction_type, notes from matched where reverse_position > :offset " +
                "and reverse_position <= :end order by " + ORDER;
    }

    public record Totals(BigDecimal balance, long matches, BigDecimal purchasesTotal) {}
    public record Row(String kind, Long id, String reference, LocalDateTime occurredAt,
                      BigDecimal debit, BigDecimal credit, BigDecimal balance,
                      String paymentMethod, String transactionType, String notes) {}

    public Totals totals(Long customerId, String term, List<String> incoming, boolean canSeePrivate) {
        return jdbc.queryForObject(totalsSql, parameters(customerId, term, incoming, canSeePrivate), (rs, row) ->
                new Totals(rs.getBigDecimal("balance"), rs.getLong("matches"),
                        rs.getBigDecimal("purchases_total")));
    }

    public List<Row> page(Long customerId, String term, List<String> incoming, boolean canSeePrivate,
                          long offset, int size) {
        var parameters = parameters(customerId, term, incoming, canSeePrivate)
                .addValue("offset", offset).addValue("end", offset + size);
        return jdbc.query(pageSql, parameters, (rs, row) -> {
            String kind = rs.getString("kind");
            LocalDateTime occurredAt = rs.getTimestamp("occurred_at").toLocalDateTime();
            if ("RETURN".equals(kind)) occurredAt = occurredAt.toLocalDate().atTime(LocalTime.MAX);
            return new Row(kind, rs.getLong("id"), rs.getString("reference"), occurredAt,
                    rs.getBigDecimal("debit"), rs.getBigDecimal("credit"), rs.getBigDecimal("balance"),
                    rs.getString("payment_method"), rs.getString("transaction_type"), rs.getString("notes"));
        });
    }

    private MapSqlParameterSource parameters(Long customerId, String term, List<String> incoming,
                                             boolean canSeePrivate) {
        return new MapSqlParameterSource().addValue("customerId", customerId)
                .addValue("term", term).addValue("incoming", incoming)
                .addValue("canSeePrivate", canSeePrivate);
    }

    private static String dateText(String column) {
        String raw = "replace(concat('', " + column + "), ' ', 'T')";
        String microseconds = "extract(microsecond from " + column + ")";
        String seconds = "extract(second from " + column + ")";
        return "case when " + microseconds + " = 0 and " + seconds + " = 0 then substring(" +
                raw + ", 1, 16) when " + microseconds + " = 0 then substring(" + raw +
                ", 1, 19) when mod(" + microseconds + ", 1000) = 0 then substring(" +
                raw + ", 1, 23) else substring(" + raw + ", 1, 26) end";
    }

    private static String binaryContains(String value, String binaryType) {
        return "locate(cast(:term as " + binaryType + "), cast(lower(" + value +
                ") as " + binaryType + ")) > 0";
    }
}
