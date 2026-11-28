import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.util.*;

public class Fines {
    public record FineSummary(String cardId, String borrowerName, BigDecimal totalFines) {}

    // Days late counts up to Date_in if the book was returned, otherwise up to today.
    private static final String DAYS_LATE = "DATEDIFF(COALESCE(BL.Date_in, CURDATE()), BL.Due_date)";
    private static final String FINE_AMT = DAYS_LATE + " * 0.25";

    // Refreshes the FINES table. Returns the number of rows added or changed.
    public int updateFines(Connection connection) throws SQLException {
        // Paid fines are left alone, unpaid ones only change if the amount is different.
        String updateSql = """
                UPDATE FINES AS F
                JOIN BOOK_LOANS AS BL ON F.Loan_id = BL.Loan_id
                SET F.Fine_amt = %s
                WHERE F.Paid = FALSE AND %s > 0 AND F.Fine_amt <> %s
                """.formatted(FINE_AMT, DAYS_LATE, FINE_AMT);

        // Late loans that do not have a fine yet.
        String insertSql = """
                INSERT INTO FINES (Loan_id, Fine_amt, Paid)
                SELECT BL.Loan_id, %s, FALSE
                FROM BOOK_LOANS AS BL
                LEFT JOIN FINES AS F ON BL.Loan_id = F.Loan_id
                WHERE F.Loan_id IS NULL AND %s > 0
                """.formatted(FINE_AMT, DAYS_LATE);

        try (Statement sqlStatement = connection.createStatement()) {
            int changed = sqlStatement.executeUpdate(updateSql);
            changed += sqlStatement.executeUpdate(insertSql);
            return changed;
        }
    }

    // Paid fines are hidden by default.
    public List<FineSummary> getFines(Connection connection) throws SQLException {
        return getFines(connection, false);
    }

    public List<FineSummary> getFines(Connection connection, boolean includePaid) throws SQLException {
        String sql = """
                SELECT BR.Card_id, BR.Bname, SUM(F.Fine_amt) AS TotalFines
                FROM FINES AS F
                JOIN BOOK_LOANS AS BL ON F.Loan_id = BL.Loan_id
                JOIN BORROWER AS BR ON BL.Card_id = BR.Card_id
                %s
                GROUP BY BR.Card_id, BR.Bname
                ORDER BY BR.Card_id
                """.formatted(includePaid ? "" : "WHERE F.Paid = FALSE");

        List<FineSummary> results = new ArrayList<>();

        try (Statement sqlStatement = connection.createStatement();
             ResultSet queryResults = sqlStatement.executeQuery(sql)) {
            while (queryResults.next()) {
                results.add(new FineSummary(
                        queryResults.getString("Card_id"),
                        queryResults.getString("Bname"),
                        queryResults.getBigDecimal("TotalFines").setScale(2, RoundingMode.HALF_UP)));
            }
        }

        return results;
    }

    // Pays every unpaid fine for the borrower and returns the amount paid.
    public BigDecimal payFines(Connection connection, String cardId) throws SQLException {
        String checkSql = """
                SELECT COUNT(*) AS Unpaid, COUNT(*) - COUNT(BL.Date_in) AS StillOut, SUM(F.Fine_amt) AS TotalFines
                FROM FINES AS F
                JOIN BOOK_LOANS AS BL ON F.Loan_id = BL.Loan_id
                WHERE BL.Card_id = ? AND F.Paid = FALSE
                """;

        BigDecimal total;

        try (PreparedStatement sqlStatement = connection.prepareStatement(checkSql)) {
            sqlStatement.setString(1, cardId);
            ResultSet queryResults = sqlStatement.executeQuery();
            queryResults.next();

            if (queryResults.getInt("Unpaid") == 0)
                throw new IllegalStateException("Borrower " + cardId + " has no unpaid fines.");

            // No partial payments, so one book still out blocks the whole payment.
            int stillOut = queryResults.getInt("StillOut");
            if (stillOut > 0)
                throw new IllegalStateException("Borrower " + cardId + " has " + stillOut
                        + " late book(s) not yet returned. Fines can be paid after check in.");

            total = queryResults.getBigDecimal("TotalFines").setScale(2, RoundingMode.HALF_UP);
        }

        String paySql = """
                UPDATE FINES AS F
                JOIN BOOK_LOANS AS BL ON F.Loan_id = BL.Loan_id
                SET F.Paid = TRUE
                WHERE BL.Card_id = ? AND F.Paid = FALSE
                """;

        try (PreparedStatement sqlStatement = connection.prepareStatement(paySql)) {
            sqlStatement.setString(1, cardId);
            sqlStatement.executeUpdate();
        }

        return total;
    }
}
