import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/*
 * Book Loans (Milestone 2, section 3): checking books out and in.
 * Based on MySQL 8.0+ and Java 17+.
 */

public class BookLoans {

    public static final int MAX_ACTIVE_LOANS = 3;
    public static final int LOAN_PERIOD_DAYS = 14;
    public static final int MAX_CHECKIN_BATCH = 3;

    /** "Book is still out" variable. */
    private static final String STILL_OUT = "Date_in IS NULL";

    /** Thrown exception when a checkout/checkin is refused */
    public static class LoanException extends Exception {
        public LoanException(String message) { super(message); }
    }

    /** a row of check-in search results */
    public record LoanRecord(int loanId, String isbn, String title, String cardId,
                             String borrowerName, LocalDate dateOut, LocalDate dueDate) {
        @Override
        public String toString() {
            return String.format("%-6d %-12s %-35.35s %-10s %-20.20s out %s  due %s",
                    loanId, isbn, title, cardId, borrowerName, dateOut, dueDate);
        }
    }

    private final Connection conn;

    public BookLoans(Connection conn) {
        this.conn = conn;
    }

    // Checking out

    /*
     * You checks out a book. This action returns the new Loan_id.
     * If the borrower or book doesn't exist, the borrower has an unpaid fine, already has 3 active loans, or the book is already out, a LoanException is thrown and no changes are made.
     */

    public int checkout(String isbn, String cardId) throws LoanException, SQLException {
        if (isbn == null || isbn.isBlank() || cardId == null || cardId.isBlank()) {
            throw new LoanException("Both an ISBN and a borrower card ID are required.");
        }
        isbn = isbn.trim();
        cardId = cardId.trim();

        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);   // all checks + insert happen!
        try {
            if (!exists("SELECT 1 FROM BORROWER WHERE Card_id = ?", cardId)) {
                throw new LoanException("There is no borrower found with card ID " + cardId + ".");
            }
            if (!exists("SELECT 1 FROM BOOK WHERE Isbn = ?", isbn)) {
                throw new LoanException("There is no book found with ISBN " + isbn + ".");
            }

            // Case 1: Unpaid fines block the checkout
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COALESCE(SUM(f.Fine_amt), 0) " +
                    "FROM FINES f JOIN BOOK_LOANS bl ON f.Loan_id = bl.Loan_id " +
                    "WHERE bl.Card_id = ? AND f.Paid = 0")) {
                ps.setString(1, cardId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    java.math.BigDecimal owed = rs.getBigDecimal(1);
                    if (owed != null && owed.signum() > 0) {
                        throw new LoanException("This borrower " + cardId + " has unpaid fines of $"
                                + owed.setScale(2, java.math.RoundingMode.HALF_UP)
                                + ". All fines must be paid before checking out!");
                    }
                }
            }

            // Case 2: Max 3 active loans
            int active = count("SELECT COUNT(*) FROM BOOK_LOANS WHERE Card_id = ? AND " + STILL_OUT, cardId);
            if (active >= MAX_ACTIVE_LOANS) {
                throw new LoanException("This borrower " + cardId + " already has " + active
                        + " books checked out (the limit is " + MAX_ACTIVE_LOANS + ")!!!");
            }

            // Case 3: Book must not be checked out (by anyone, that includes this borrower)
            if (exists("SELECT 1 FROM BOOK_LOANS WHERE Isbn = ? AND " + STILL_OUT, isbn)) {
                throw new LoanException("This book " + isbn + " is not available; it is already checked out!!!");
            }

            // If all three cases don't block the checkout, create the loan, due exactly 14 days from today
            LocalDate today = LocalDate.now();
            LocalDate due = today.plusDays(LOAN_PERIOD_DAYS);
            int loanId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO BOOK_LOANS (Isbn, Card_id, Date_out, Due_date, Date_in) " +
                    "VALUES (?, ?, ?, ?, NULL)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, isbn);
                ps.setString(2, cardId);
                ps.setDate(3, Date.valueOf(today));
                ps.setDate(4, Date.valueOf(due));
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("The loan inserted but no Loan_id was returned!");
                    loanId = keys.getInt(1);
                }
            }

            conn.commit();
            return loanId;
        } catch (LoanException | SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    // Checking in

    /**
     * Finds active (not yet returned) loans. 
     * Single search box, case-insensitive: matches ISBN, card ID, or any substring of the borrower's name.
     * A blank query returns all active loans.
     */

    public List<LoanRecord> findActiveLoans(String query) throws SQLException {
        String q = "%" + (query == null ? "" : query.trim().toLowerCase()) + "%";
        String sql =
                "SELECT bl.Loan_id, bl.Isbn, b.Title, bl.Card_id, br.Bname, bl.Date_out, bl.Due_date " +
                "FROM BOOK_LOANS bl " +
                "JOIN BOOK b      ON b.Isbn = bl.Isbn " +
                "JOIN BORROWER br ON br.Card_id = bl.Card_id " +
                "WHERE bl.Date_in IS NULL AND (" +
                "  LOWER(bl.Isbn) LIKE ? OR LOWER(bl.Card_id) LIKE ? OR LOWER(br.Bname) LIKE ?) " +
                "ORDER BY bl.Due_date, bl.Loan_id";

        List<LoanRecord> results = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, q);
            ps.setString(2, q);
            ps.setString(3, q);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(new LoanRecord(
                            rs.getInt(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5),
                            rs.getDate(6).toLocalDate(), rs.getDate(7).toLocalDate()));
                }
            }
        }
        return results;
    }

    /*
     * Checks in 1-3 selected loans through the Loan_id, setting Date_in to today.
     * If any loan doesn't exist or is already returned, then none are checked in.
     * Returns the number of books checked in!
     */

    public int checkin(List<Integer> loanIds) throws LoanException, SQLException {
        if (loanIds == null || loanIds.isEmpty()) {
            throw new LoanException("Please select at least one loan to check in.");
        }
        if (loanIds.size() > MAX_CHECKIN_BATCH) {
            throw new LoanException("Remember: You can check in at most " + MAX_CHECKIN_BATCH + " books at a time.");
        }
        if (loanIds.stream().distinct().count() != loanIds.size()) {
            throw new LoanException("A Loan ID cannot be selected more than once.");
        }

        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            Date today = Date.valueOf(LocalDate.now());
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE BOOK_LOANS SET Date_in = ? WHERE Loan_id = ? AND " + STILL_OUT)) {
                for (int id : loanIds) {
                    ps.setDate(1, today);
                    ps.setInt(2, id);
                    if (ps.executeUpdate() != 1) {
                        throw new LoanException("The loan " + id + " does not exist or was already checked in!!!");
                    }
                }
            }
            conn.commit();
            return loanIds.size();
        } catch (LoanException | SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    /* Convenience overload: checkin(101, 102). */
    public int checkin(Integer... loanIds) throws LoanException, SQLException {
        return checkin(List.of(loanIds));
    }

    // the helper methods for checking existence and counting rows

    private boolean exists(String sql, String param) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private int count(String sql, String param) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}