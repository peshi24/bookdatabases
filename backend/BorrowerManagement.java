
import java.sql.*;
import java.util.Scanner;

public class BorrowerManagement {

    private static Connection getConnection() throws SQLException {
        String url = System.getProperty("db.url", System.getenv("DB_URL"));
        String user = System.getProperty("db.user", System.getenv("DB_USER"));
        String password = System.getProperty(
            "db.password", System.getenv("DB_PASSWORD"));

        return DriverManager.getConnection(url, user, password);
    }

    public static String createBorrower(
            String ssn, String borrowerName, String address, String phone) {
        try (Connection conn = getConnection()) {
            return createBorrower(conn, borrowerName, ssn, address, phone);
        } catch (SQLException e) {
            return "Database error: " + e.getMessage();
        }
    }

    public static String createBorrower(
            Connection conn,
            String borrowerName,
            String ssn,
            String address,
            String phone) {

        if (conn == null) {
            return "Database error: No database connection is available.";
        }

        String[] requiredFields = {borrowerName, ssn, address};
        for (String field : requiredFields) {
            if (field == null || field.isBlank()) {
                return "Error: Name, SSN, and address are required.";
            }
        }

        borrowerName = borrowerName.trim();
        ssn = ssn.trim();
        address = address.trim();
        phone = phone == null ? null : phone.trim();
        if (phone != null && phone.isBlank()) {
            phone = null;
        }

        if (!ssn.matches("\\d{3}-\\d{2}-\\d{4}") &&
                !ssn.matches("\\d{9}")) {
            return "Error: SSN must be in XXX-XX-XXXX format.";
        }
        if (ssn.matches("\\d{9}")) {
            ssn = ssn.substring(0, 3) + "-" + ssn.substring(3, 5)
                    + "-" + ssn.substring(5);
        }

        boolean originalAutoCommit = true;
        try {
            originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            String checkQuery =
                "SELECT Card_id FROM BORROWER WHERE Ssn = ?";

            try (PreparedStatement stmt =
                    conn.prepareStatement(checkQuery)) {
                stmt.setString(1, ssn);

                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        conn.rollback();
                        return "Error: Borrower already has a library card.";
                    }
                }
            }

            int maxNumber = 0;
            String idQuery =
                "SELECT Card_id FROM BORROWER WHERE Card_id LIKE 'ID%'";

            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(idQuery)) {
                while (rs.next()) {
                    String cardId = rs.getString(1);
                    if (cardId != null && cardId.length() > 2) {
                        try {
                            maxNumber = Math.max(
                                maxNumber,
                                Integer.parseInt(cardId.substring(2)));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }

            String cardId = String.format("ID%06d", maxNumber + 1);
            String insertQuery =
                "INSERT INTO BORROWER (Card_id, Ssn, Bname, Address, Phone) " +
                "VALUES (?, ?, ?, ?, ?)";

            try (PreparedStatement stmt =
                    conn.prepareStatement(insertQuery)) {
                stmt.setString(1, cardId);
                stmt.setString(2, ssn);
                stmt.setString(3, borrowerName);
                stmt.setString(4, address);
                stmt.setString(5, phone);
                stmt.executeUpdate();
            }

            conn.commit();
            return "Borrower successfully created! Card ID: " + cardId;
        } catch (SQLException e) {
            try {
                conn.rollback();
            } catch (SQLException rollbackError) {
                e.addSuppressed(rollbackError);
            }
            return "Database error: " + e.getMessage();
        } finally {
            try {
                conn.setAutoCommit(originalAutoCommit);
            } catch (SQLException e) {
            }
        }
    }

    public static void main(String[] args) {

        try (Scanner scanner = new Scanner(System.in)) {

        System.out.println("=== Borrower Management ===");

        System.out.print("Borrower name: ");
        String borrowerName = scanner.nextLine();

        System.out.print("SSN: ");
        String ssn = scanner.nextLine();

        System.out.print("Address: ");
        String address = scanner.nextLine();

        System.out.print("Phone: ");
        String phone = scanner.nextLine();

        String result = createBorrower(
            ssn, borrowerName, address, phone
        );

        System.out.println(result);
    }
}
}

