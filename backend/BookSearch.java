import java.util.*;
import java.sql.*;

public class BookSearch {
    public record BookSearchResult(String isbn, String title, String authors, String status) {}

    public List<BookSearchResult> search(Connection connection, String query) throws SQLException {
        if (query == null || query.isBlank())
            return List.of();

        // Trim one or more whitespaces before adding to tokens.
        String[] tokens = query.trim().toLowerCase().split("\\s+");

        StringBuilder sql = getSearchQuery(tokens);

        List<BookSearchResult> results = new ArrayList<>();

        // Use connection in a try-block to run SQL queries against librarymanagement.
        try (PreparedStatement sqlStatement = connection.prepareStatement(sql.toString())) {
            int placeholderPos = 1;
            // Wildcards around the tokens to match anywhere a token shows.
            for (String token : tokens) {
                sqlStatement.setString(placeholderPos++, "%" + token + "%");
                sqlStatement.setString(placeholderPos++, "%" + token + "%");
                sqlStatement.setString(placeholderPos++, "%" + token + "%");
            }

            // ResultSet object to return the SQL query.
            ResultSet queryResults = sqlStatement.executeQuery();
            while (queryResults.next()) {
                String isbn = queryResults.getString("Isbn");
                String title = queryResults.getString("Title");
                String authors = queryResults.getString("Authors");
                
                if (authors == null) authors = "";
                // Only count ActiveLoans if the book is still checked out.
                String status = queryResults.getInt("ActiveLoans") > 0 ? "OUT" : "IN";
                
                results.add(new BookSearchResult(isbn, title, authors, status));
            }
        }

        return results;
    }

    private static StringBuilder getSearchQuery(String[] tokens) {
        StringBuilder sql = new StringBuilder("""
                SELECT B.Isbn, B.Title, GROUP_CONCAT(A.Name SEPARATOR ', ') AS Authors, COUNT(BL.Loan_id) AS ActiveLoans
                FROM BOOK AS B
                LEFT JOIN BOOK_AUTHORS AS BA ON B.Isbn = BA.Isbn
                LEFT JOIN AUTHORS AS A ON BA.Author_id = A.Author_id
                LEFT JOIN BOOK_LOANS AS BL ON B.Isbn = BL.Isbn AND BL.Date_in IS NULL
                GROUP BY B.Isbn, B.Title
                HAVING\s""");

        // Each search must have at least one token to be searchable.
        for (int i = 0; i < tokens.length; i++) {
            if (i > 0)
                sql.append(" AND ");
            sql.append(" (B.Isbn LIKE ? OR B.Title LIKE ? OR Authors LIKE ?)");
        }
        return sql;
    }
}
