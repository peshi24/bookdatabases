# CS-4347 Library Database Project

This project implements the Milestone 2 library management application for **CS-4347: Database Systems**. It uses Java JDBC to connect to a MySQL database and provides a terminal-based interface for managing books, borrowers, loans, and fines.

### Features
- Search books by ISBN, title, or author.
- Check out and return books.
- Register new borrowers.
- Calculate and view overdue fines.
- Pay eligible outstanding fines.

*GUI functionality is reserved for Milestone 3.*

## Project Structure

- `backend/` – Java application source files.
- `sql/1_load_source_data.sql` – Creates source tables and loads the provided data.
- `sql/2_normalize_and_integrate.sql` – Creates the normalized database schema and integrates records.
- `sql/test.sql` – Optional database test script.
- `data/` – Original CSV files.
- `mysql-connector-j-26.10.0.jar` – MySQL JDBC driver.

## Requirements

- Java JDK 17+
- MySQL Server 8.0+
- MySQL Workbench or another MySQL client

Check your Java installation:

```bash
java -version
javac -version
```

## Database Setup

1. Start MySQL Server and connect through MySQL Workbench.
2. Run `sql/1_load_source_data.sql`.
3. Run `sql/2_normalize_and_integrate.sql`.

The scripts create the `LibraryManagement` database with the following tables:

- `BOOK`
- `AUTHORS`
- `BOOK_AUTHORS`
- `BORROWER`
- `BOOK_LOANS`
- `FINES`

Both scripts can be rerun to recreate their respective tables.

Alternatively, run from the project root:

```bash
mysql -u root -p < sql/1_load_source_data.sql
mysql -u root -p < sql/2_normalize_and_integrate.sql
```

Optional database test:

```bash
mysql -u root -p librarymanagement < sql/test.sql
```

## Compile the Application

Run from the project root.

**Windows:**

```bash
javac -encoding UTF-8 -cp ".;mysql-connector-j-26.10.0.jar" backend\*.java
```

**macOS / Linux:**

```bash
javac -encoding UTF-8 -cp ".:mysql-connector-j-26.10.0.jar" backend/*.java
```

## Run the Application

The application connects to:

```text
jdbc:mysql://localhost:3306/librarymanagement
```

It uses the MySQL `root` account by default and prompts for your password at startup.

Navigate to the backend directory:

```bash
cd backend
```

**Windows:**

```bash
java -cp ".;../mysql-connector-j-26.10.0.jar" Main
```

**macOS / Linux:**

```bash
java -cp ".:../mysql-connector-j-26.10.0.jar" Main
```
or

run:

```bash
java -cp ".:../mysql-connector-j-26.10.0.jar;backend" Main
```

If `System.console()` is unavailable, the application reads the password from standard input.

## Application Menu

| Option | Functionality |
|---|---|
| 1. Search Books | Search by ISBN, title, or author. Supports partial, case-insensitive matches. |
| 2. Check Out Book | Check out a book using its ISBN and borrower card ID. |
| 3. Check In Book(s) | Search active loans by ISBN, card ID, or borrower name. Return up to three loans at once. |
| 4. Add New Borrower | Register a borrower with a name, SSN, and address. Phone number is optional. |
| 5. Manage Fines | Refresh fines, view unpaid or all fines, and pay eligible fines. |
| 0. Exit | Close the application. |

### Borrower and Loan Rules

- Each borrower can have a maximum of 3 active loans.
- Books have a 14-day checkout period.
- Borrowers with unpaid fines cannot check out additional books.
- Books must be available before checkout.
- SSNs accept `123456789` or `123-45-6789` formats.
- Borrower card IDs are automatically generated using the `IDxxxxx` format.
- Duplicate SSNs are rejected.

### Fine Rules

- Returned books: Fine calculated from the due date through the return date.
- Unreturned books: Fine calculated from the due date through the current date.
- Daily fine rate: **$0.25 per calendar day**.
- Fine amounts use `DECIMAL(6,2)`.
- Payment status uses Boolean/`TINYINT`.
- Partial payments are not supported.
- Fines for books that have not been returned cannot be paid.
- Paying fines marks all eligible unpaid fines for that borrower as paid.

## Troubleshooting

**Database connection errors**
- Make sure MySQL Server is running.
- Verify your password and database name.
- Check the database URL and `USER` value in `backend/Main.java`.

**Database doesn't have all the correct tables**
- Run test.sql to verify that the database has all the tables that it needs

**`ClassNotFoundException: com.mysql.cj.jdbc.Driver`**
- Make sure `mysql-connector-j-26.10.0.jar` is included in both compile and run commands.
- Verify the JAR is in the project root.

**MySQL permission errors**
- Ensure your MySQL account has permission to create and modify databases and tables.

**No books found / Empty database**
- Run `1_load_source_data.sql` first, followed by `2_normalize_and_integrate.sql`.
- Verify that `LibraryManagement` contains the expected tables and records.   
