
import java.io.Console;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;

/*
  entry point for the library management system
  main handles user input/output and delegates database operations to libraryservice
  libraryservice routes requests to booksearch, bookloans, borrower management, and fines
  the same jdbc connection is shared by all components so menu actions use one database session
 */

public class Main {
    private static final String DB_URL =
            "jdbc:mysql://localhost:3306/librarymanagement";
    private static final String USER = "root";

    public static void main(String[] args) {
        Console console = System.console();

        // scanner handles menu input and also collects the mysql password when no console is available
        try (Scanner scanner = new Scanner(System.in)) {

            String password;

            // use the console password prompt when possible so entered characters remain hidden
            if (console != null) {
                char[] passwordChars = console.readPassword("MySQL password: ");
                password = new String(passwordChars);

                // clear the temporary password characters after constructing the password string
                Arrays.fill(passwordChars, '\0');
            } else {
                System.out.print("MySQL password: ");
                password = scanner.nextLine();
            }

            // open the shared jdbc connection and close it automatically when the menu loop exits
            try (Connection conn =
                         DriverManager.getConnection(DB_URL, USER, password)) {

                System.out.println("Connected to MySQL successfully!");
                System.out.println("Connected database: " + conn.getCatalog());

                LibraryService library = new LibraryService(conn);
                boolean running = true;

                // display each menu choice to a focused input handler until the user exits
                while (running) {
                    printMenu();
                    String choice = scanner.nextLine().trim();

                    switch (choice) {
                        case "1" -> handleSearch(scanner, library);
                        case "2" -> handleCheckout(scanner, library);
                        case "3" -> handleCheckin(scanner, library);
                        case "4" -> handleCreateBorrower(scanner, library);
                        case "5" -> handleManageFines(scanner, library);

                        case "0" -> {
                            running = false;
                            System.out.println("Exiting Library System.");
                        }

                        default ->
                                System.out.println("Invalid option. Please choose 0-5.");
                    }
                }

            } catch (SQLException e) {
                System.err.println(
                        "Could not connect to or use the database: "
                                + e.getMessage());
            }

        } catch (Exception e) {
            System.err.println(
                    "An unexpected error occurred: " + e.getMessage());
        }
    }

    // print menu options and prompt the user to choose one
    private static void printMenu() {
        System.out.println("\n=== LIBRARY MANAGEMENT SYSTEM ===");
        System.out.println("1. Search Books");
        System.out.println("2. Check Out Book");
        System.out.println("3. Check In Book(s)");
        System.out.println("4. Add New Borrower");
        System.out.println("5. Manage Fines");
        System.out.println("0. Exit");
        System.out.print("Select an option: ");
    }

    // validate  search text and send it to booksearch through the library facade
    private static void handleSearch(
            Scanner scanner, LibraryService library) {

        System.out.print("Enter search text (ISBN, Title, or Author): ");
        String query = scanner.nextLine().trim();

        if (query.isEmpty()) {
            System.out.println(
                    "Search cannot be blank. Enter at least one word.");
            return;
        }

        try {
            library.searchBooks(query);
        } catch (SQLException e) {
            System.out.println("Book search failed: " + e.getMessage());
        }
    }

    // collect the isbn and borrower card id needed for checkout and surface database rule failures
    private static void handleCheckout(
            Scanner scanner, LibraryService library) {

        System.out.print("Enter Book ISBN: ");
        String isbn = scanner.nextLine().trim();

        System.out.print("Enter Borrower Card ID: ");
        String cardId = scanner.nextLine().trim();

        if (isbn.isEmpty() || cardId.isEmpty()) {
            System.out.println(
                    "Both ISBN and borrower card ID are required.");
            return;
        }

        try {
            System.out.println(library.checkoutBook(isbn, cardId));
        } catch (SQLException e) {
            System.out.println(
                    "Checkout failed because of a database error: "
                            + e.getMessage());
        }
    }

    // search active loans, let the user select loan ids, and reject blank, duplicate, or invalid values
    private static void handleCheckin(
            Scanner scanner, LibraryService library) {

        System.out.print(
                "Search active loans by ISBN, Card ID, or Borrower Name (blank = all): ");
        String searchTerm = scanner.nextLine().trim();

        List<BookLoans.LoanRecord> matches;

        try {
            matches = library.searchActiveLoans(searchTerm);
        } catch (SQLException e) {
            System.out.println("Loan search failed: " + e.getMessage());
            return;
        }

        if (matches.isEmpty()) {
            System.out.println("No active loans found matching that query.");
            return;
        }

        System.out.println(
                "\nLoan ID ISBN         TITLE                                CARD ID    BORROWER             OUT / DUE");

        for (BookLoans.LoanRecord loan : matches) {
            System.out.println(loan);
        }

        System.out.print(
                "Enter 1 to 3 Loan IDs to check in (comma-separated): ");
        String input = scanner.nextLine().trim();

        if (input.isEmpty()) {
            System.out.println("No Loan IDs entered; check-in cancelled.");
            return;
        }

        String[] parts = input.split(",", -1);

        if (parts.length < 1 ||
                parts.length > BookLoans.MAX_CHECKIN_BATCH) {

            System.out.println(
                    "Error: Select between 1 and "
                            + BookLoans.MAX_CHECKIN_BATCH + " loans.");
            return;
        }

        List<Integer> loanIds = new ArrayList<>();
        Set<Integer> uniqueIds = new HashSet<>();

        // parse each comma-separated id once and stop immediately if any value is unusable
        for (String part : parts) {
            String trimmed = part.trim();

            if (trimmed.isEmpty()) {
                System.out.println("Error: A Loan ID in the list is blank.");
                return;
            }

            final int id;

            try {
                id = Integer.parseInt(trimmed);
            } catch (NumberFormatException e) {
                System.out.println(
                        "Error: Loan IDs must be whole numbers.");
                return;
            }

            if (id <= 0) {
                System.out.println(
                        "Error: Loan IDs must be positive numbers.");
                return;
            }

            if (!uniqueIds.add(id)) {
                System.out.println(
                        "Error: Duplicate Loan ID " + id + " entered.");
                return;
            }

            loanIds.add(id);
        }

        try {
            System.out.println(library.checkinBooks(loanIds));
        } catch (SQLException e) {
            System.out.println(
                    "Check-in failed because of a database error: "
                            + e.getMessage());
        }
    }

    // gather and validate the four required borrower fields before creating a library card
    private static void handleCreateBorrower(
            Scanner scanner, LibraryService library) {

        System.out.println("\n=== CREATE BORROWER ===");

        System.out.print("Full name: ");
        String name = scanner.nextLine().trim();

        System.out.print("SSN (XXX-XX-XXXX): ");
        String ssn = scanner.nextLine().trim();

        System.out.print("Address: ");
        String address = scanner.nextLine().trim();

        System.out.print("Phone: ");
        String phone = scanner.nextLine().trim();

        if (name.isEmpty() || ssn.isEmpty()
                || address.isEmpty()) {

            System.out.println(
                    "Name, SSN, and address are required.");
            return;
        }

        try {
            System.out.println(
                    library.createBorrower(name, ssn, address, phone));
        } catch (SQLException e) {
            System.out.println(
                    "Borrower creation failed: " + e.getMessage());
        }
    }

    // keep the fines workflow open until the user chooses to return to the main menu
    private static void handleManageFines(
            Scanner scanner, LibraryService library) {

        boolean managingFines = true;

        while (managingFines) {
            System.out.println("\n=== MANAGE FINES ===");
            System.out.println("1. Update / Refresh Fines");
            System.out.println("2. Display Unpaid Fines");
            System.out.println("3. Display All Fines (Including Paid)");
            System.out.println("4. Pay Fines");
            System.out.println("0. Return to Main Menu");
            System.out.print("Select an option: ");

            String choice = scanner.nextLine().trim();

            switch (choice) {

                // recompute fines for overdue books and report how many fine records changed
                case "1" -> {
                    try {
                        int updated = library.updateFines();

                        System.out.println(
                                "Fines updated successfully. "
                                        + updated + " record(s) added or changed.");

                    } catch (SQLException e) {
                        System.out.println(
                                "Could not update fines: " + e.getMessage());
                    }
                }

                // retrieve unpaid fine totals for borrowers who still owe money
                case "2" -> displayFines(scanner, library, false);

                // retrieve both paid and unpaid totals to provide a complete fine summary
                case "3" -> displayFines(scanner, library, true);

                // validate the card id and mark all eligible unpaid fines as paid for that borrower
                case "4" -> {
                    System.out.print("Enter Borrower Card ID: ");
                    String cardId = scanner.nextLine().trim();

                    if (cardId.isEmpty()) {
                        System.out.println("Card ID cannot be blank.");
                        break;
                    }

                    try {
                        BigDecimal amountPaid = library.payFines(cardId);

                        System.out.println(
                                "Payment successful! Amount paid: $"
                                        + amountPaid);

                    } catch (IllegalStateException e) {
                        System.out.println(e.getMessage());

                    } catch (SQLException e) {
                        System.out.println(
                                "Could not process fine payment: "
                                        + e.getMessage());
                    }
                }

                case "0" -> managingFines = false;

                default ->
                        System.out.println(
                                "Invalid option. Please choose 0-4.");
            }
        }
    }

    // format fine summaries for terminal output and keep database errors separate from empty results
    private static void displayFines(
            Scanner scanner,
            LibraryService library,
            boolean includePaid) {

        try {
            List<Fines.FineSummary> results =
                    library.getFines(includePaid);

            if (results.isEmpty()) {
                System.out.println("No fines found.");
                return;
            }

            System.out.println("\n=== FINE SUMMARY ===");
            System.out.printf(
                    "%-15s %-35s %s%n",
                    "CARD ID", "BORROWER NAME", "TOTAL FINES");

            System.out.println(
                    "---------------------------------------------------------------");

            for (Fines.FineSummary fine : results) {
                System.out.printf(
                        "%-15s %-35s $%s%n",
                        fine.cardId(),
                        fine.borrowerName(),
                        fine.totalFines());
            }

        } catch (SQLException e) {
            System.out.println(
                    "Could not retrieve fines: " + e.getMessage());
        }
    }
}


/*
 * adapter/facade layer
 * libraryservice gives main a small set of database operations instead of exposing sql details
 * it preserves the active connection and routes calls to bookloans, booksearch, borrower management, and fines
 * this keeps menu handlers focused on input collection and user-friendly output
 */

class LibraryService {

    private final BookLoans bookLoans;
    private final BookSearch bookSearch;
    private final Fines fines;
    private final Connection conn;

    LibraryService(Connection conn) {
        if (conn == null) {
            throw new IllegalArgumentException(
                    "Database connection must not be null.");
        }

        this.conn = conn;
        this.bookLoans = new BookLoans(conn);
        this.bookSearch = new BookSearch();
        this.fines = new Fines();
    }

    // pass the search criteria to booksearch and format matching books in a readable table
    void searchBooks(String query) throws SQLException {
        List<BookSearch.BookSearchResult> results =
                bookSearch.search(conn, query);

        if (results.isEmpty()) {
            System.out.println(
                    "No books found. (Check that the search is not blank.)");
            return;
        }

        System.out.printf(
                "%-15s %-50s %-35s %s%n",
                "ISBN", "TITLE", "AUTHORS", "STATUS");

        for (BookSearch.BookSearchResult book : results) {
            System.out.printf(
                    "%-15s %-50.50s %-35.35s %s%n",
                    book.isbn(),
                    book.title(),
                    book.authors(),
                    book.status());
        }
    }

    // enforce borrower eligibility and loan rules through bookloans while converting rule failures into messages
    String checkoutBook(String isbn, String cardId) throws SQLException {
        try {
            int loanId = bookLoans.checkout(isbn, cardId);

            return "Checkout successful. New Loan ID: " + loanId;

        } catch (BookLoans.LoanException e) {
            return "Checkout refused: " + e.getMessage();
        }
    }

    // return matching active-loan records for display and for user-selected check-in ids
    List<BookLoans.LoanRecord> searchActiveLoans(String searchTerm)
            throws SQLException {

        return bookLoans.findActiveLoans(searchTerm);
    }

    // pass validated, unique loan ids to bookloans and report each successful or refused check-in batch
    String checkinBooks(List<Integer> loanIds) throws SQLException {
        try {
            int checkedIn = bookLoans.checkin(loanIds);

            return "Successfully checked in " + checkedIn + " book(s).";

        } catch (BookLoans.LoanException e) {
            return "Check-in refused: " + e.getMessage();
        }
    }

    // send normalized borrower fields to borrower management and return the generated card id or error
    String createBorrower(
            String name, String ssn, String address, String phone)
            throws SQLException {

        return BorrowerManagement.createBorrower(
                conn, name, ssn, address, phone);
    }

    // refresh fine records for newly overdue loans and return the number of records changed
    int updateFines() throws SQLException {
        return fines.updateFines(conn);
    }

    // retrieve only unpaid totals unless the caller explicitly requests paid and unpaid totals together
    List<Fines.FineSummary> getFines(boolean includePaid)
            throws SQLException {

        return fines.getFines(conn, includePaid);
    }

    // pay every eligible unpaid fine attached to the supplied borrower card id
    BigDecimal payFines(String cardId) throws SQLException {
        return fines.payFines(conn, cardId);
    }
}
