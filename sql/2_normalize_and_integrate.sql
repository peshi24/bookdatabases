-- CS-4347 Library Project, Milestone 1 - step 2 of 2
-- Normalizes the raw tables (from 1_load_source_data.sql) into 3NF:
-- BOOK, AUTHORS, BOOK_AUTHORS, BORROWER (+ empty BOOK_LOANS, FINES)
-- Requires MySQL 8.0+. Run: open in MySQL Workbench, click Execute All (lightning bolt).
-- Result tab 1 = 19 checks (all PASS); tabs 2-5 = books, authors, book_authors, borrowers.

SET NAMES utf8mb4;
SET @OLD_SQL_NOTES = @@SQL_NOTES;
SET SQL_NOTES = 0;

CREATE DATABASE IF NOT EXISTS LibraryManagement;
USE LibraryManagement;

SET @source_books     = (SELECT COUNT(*) FROM Books);
SET @source_borrowers = (SELECT COUNT(*) FROM borrowers);

DROP TABLE IF EXISTS FINES;
DROP TABLE IF EXISTS BOOK_LOANS;
DROP TABLE IF EXISTS BOOK_AUTHORS;
DROP TABLE IF EXISTS AUTHORS;
DROP TABLE IF EXISTS BOOK;
DROP TABLE IF EXISTS BORROWER;
DROP TABLE IF EXISTS work_numbers;
DROP TABLE IF EXISTS work_not_a_name;
DROP TABLE IF EXISTS work_author_list;
DROP TABLE IF EXISTS work_author;
DROP FUNCTION IF EXISTS ProperCase;


-- ProperCase(): one case convention for titles and names.
-- Trims and collapses spaces, then capitalises the first letter of every word,
-- plus O'Brien / D'Este / L'Engle / 'Tis, McDonald, and Roman numerals (II, VIII).
DELIMITER $$

CREATE FUNCTION ProperCase(txt VARCHAR(500) CHARSET utf8mb4)
RETURNS VARCHAR(500) CHARSET utf8mb4 COLLATE utf8mb4_bin
DETERMINISTIC
NO SQL
BEGIN
    DECLARE s      VARCHAR(1100) CHARSET utf8mb4 COLLATE utf8mb4_bin;
    DECLARE marker VARCHAR(1)    CHARSET utf8mb4 COLLATE utf8mb4_bin DEFAULT CHAR(1 USING utf8mb4);
    DECLARE p      INT;

    IF txt IS NULL THEN
        RETURN NULL;
    END IF;

    -- clean spacing; curly apostrophe (hex E28099) -> plain apostrophe
    SET s = REPLACE(REPLACE(txt, marker, ''), _utf8mb4 X'E28099', '''');
    SET s = CONCAT(' ', LOWER(TRIM(REGEXP_REPLACE(s, '[[:space:]]+', ' '))));

    -- mark the first character of every word
    SET s = REGEXP_REPLACE(s, '(?<=[^[:alnum:]''])([[:lower:]''])', CONCAT(marker, '$1'), 1, 0, 'c');

    -- mark the extra capitals: O'Brien-style, Mc, Roman numerals
    SET s = REGEXP_REPLACE(
                s,
                CONCAT('(?:',
                                '(?<=', marker, '[odl]?'')(?=[[:alpha:]]{3})',
                           '|', '(?<=', marker, 'mc)(?=[a-z]{3})',
                           '|', '(?<=', marker, '[ivx]{1,8})(?=[ivx]{1,9}(?![[:alnum:]]))',
                       ')(.)'),
                CONCAT(marker, '$1'), 1, 0, 'c');

    -- marker + letter -> capital letter
    SET p = LOCATE(marker, s);
    WHILE p > 0 DO
        SET s = INSERT(s, p, 2, UPPER(SUBSTRING(s, p + 1, 1)));
        SET p = LOCATE(marker, s);
    END WHILE;

    RETURN SUBSTRING(s, 2);
END$$

DELIMITER ;


-- Schema
CREATE TABLE BOOK (
    Isbn  VARCHAR(10)  NOT NULL,
    Title VARCHAR(255) NOT NULL,
    PRIMARY KEY (Isbn)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE AUTHORS (
    Author_id INT          NOT NULL AUTO_INCREMENT,
    Name      VARCHAR(255) NOT NULL,
    PRIMARY KEY (Author_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BOOK_AUTHORS (
    Author_id INT         NOT NULL,
    Isbn      VARCHAR(10) NOT NULL,
    PRIMARY KEY (Author_id, Isbn),
    KEY idx_book_authors_isbn (Isbn),
    CONSTRAINT fk_book_authors_author FOREIGN KEY (Author_id) REFERENCES AUTHORS (Author_id),
    CONSTRAINT fk_book_authors_book   FOREIGN KEY (Isbn)      REFERENCES BOOK (Isbn)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BORROWER (
    Card_id VARCHAR(10)  NOT NULL,
    Ssn     VARCHAR(11)  NOT NULL,
    Bname   VARCHAR(100) NOT NULL,
    Address VARCHAR(100) NOT NULL,
    Phone   VARCHAR(20)  NULL,
    PRIMARY KEY (Card_id),
    UNIQUE KEY uq_borrower_ssn (Ssn)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE BOOK_LOANS (
    Loan_id  INT         NOT NULL AUTO_INCREMENT,
    Isbn     VARCHAR(10) NOT NULL,
    Card_id  VARCHAR(10) NOT NULL,
    Date_out DATE        NOT NULL,
    Due_date DATE        NOT NULL,
    Date_in  DATE        NULL,
    PRIMARY KEY (Loan_id),
    KEY idx_book_loans_isbn (Isbn),
    KEY idx_book_loans_card (Card_id),
    CONSTRAINT fk_book_loans_book     FOREIGN KEY (Isbn)    REFERENCES BOOK (Isbn),
    CONSTRAINT fk_book_loans_borrower FOREIGN KEY (Card_id) REFERENCES BORROWER (Card_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE FINES (
    Loan_id  INT          NOT NULL,
    Fine_amt DECIMAL(6,2) NOT NULL DEFAULT 0.00,
    Paid     BOOLEAN      NOT NULL DEFAULT FALSE,
    PRIMARY KEY (Loan_id),
    CONSTRAINT fk_fines_loan FOREIGN KEY (Loan_id) REFERENCES BOOK_LOANS (Loan_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;


-- BOOK
INSERT INTO BOOK (Isbn, Title)
SELECT ISBN10, ProperCase(Title)
FROM Books;


-- AUTHORS and BOOK_AUTHORS: split the comma-separated Author column
SET @max_names = (SELECT MAX(CHAR_LENGTH(Author) - CHAR_LENGTH(REPLACE(Author, ',', '')) + 1) FROM Books);

CREATE TABLE work_numbers (
    n INT NOT NULL,
    PRIMARY KEY (n)
) ENGINE=InnoDB;

INSERT INTO work_numbers (n)
WITH RECURSIVE seq (n) AS (
    SELECT 1
    UNION ALL
    SELECT n + 1 FROM seq WHERE n < @max_names
)
SELECT n FROM seq;

-- entries that are not people (as ProperCase returns them)
CREATE TABLE work_not_a_name (
    Name VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (Name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO work_not_a_name (Name)
VALUES (''), ('(None)'), ('Etc.'), ('More');

-- one row per book and position in its author list
CREATE TABLE work_author_list (
    Isbn VARCHAR(10)  NOT NULL,
    Pos  INT          NOT NULL,
    Name VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (Isbn, Pos),
    KEY idx_work_author_list_name (Name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO work_author_list (Isbn, Pos, Name)
SELECT b.ISBN10,
       n.n,
       ProperCase(SUBSTRING_INDEX(SUBSTRING_INDEX(b.Author, ',', n.n), ',', -1))
FROM Books AS b
JOIN work_numbers AS n
  ON n.n <= CHAR_LENGTH(b.Author) - CHAR_LENGTH(REPLACE(b.Author, ',', '')) + 1;

-- one Author_id per distinct name, in alphabetical order
CREATE TABLE work_author (
    Author_id INT          NOT NULL,
    Name      VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    PRIMARY KEY (Author_id),
    UNIQUE KEY uq_work_author_name (Name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO work_author (Author_id, Name)
SELECT ROW_NUMBER() OVER (ORDER BY Name), Name
FROM (SELECT DISTINCT Name
      FROM work_author_list
      WHERE Name NOT IN (SELECT Name FROM work_not_a_name)) AS distinct_names;

INSERT INTO AUTHORS (Author_id, Name)
SELECT Author_id, Name
FROM work_author;

INSERT INTO BOOK_AUTHORS (Author_id, Isbn)
SELECT DISTINCT a.Author_id, l.Isbn
FROM work_author_list AS l
JOIN work_author AS a ON a.Name = l.Name;


-- BORROWER
INSERT INTO BORROWER (Card_id, Ssn, Bname, Address, Phone)
SELECT id,
       ssn,
       ProperCase(CONCAT(first_name, ' ', last_name)),
       CONCAT(address, ', ', city, ', ', state),
       phone
FROM borrowers;

COMMIT;


-- Checks: every row must say PASS
SELECT c.check_name,
       c.expected,
       c.actual,
       IF(c.expected = c.actual, 'PASS', 'FAIL') AS result
FROM (
    SELECT  1 AS check_no, 'BOOK: one row per book in the source file' AS check_name,
            @source_books AS expected,
            (SELECT COUNT(*) FROM BOOK) AS actual
    UNION ALL
    SELECT  2, 'BOOK: source ISBNs that are missing',
            0,
            (SELECT COUNT(*) FROM Books AS s LEFT JOIN BOOK AS b ON b.Isbn = s.ISBN10 WHERE b.Isbn IS NULL)
    UNION ALL
    SELECT  3, 'BOOK: ISBNs that are not 10 characters',
            0,
            (SELECT COUNT(*) FROM BOOK WHERE CHAR_LENGTH(Isbn) <> 10)
    UNION ALL
    SELECT  4, 'BOOK: blank titles',
            0,
            (SELECT COUNT(*) FROM BOOK WHERE Title = '')
    UNION ALL
    SELECT  5, 'BOOK: titles with stray or double spaces',
            0,
            (SELECT COUNT(*) FROM BOOK WHERE Title LIKE ' %' OR Title LIKE '% ' OR Title LIKE '%  %')
    UNION ALL
    SELECT  6, 'BOOK: titles with a word that starts in lower case',
            0,
            (SELECT COUNT(*) FROM BOOK WHERE REGEXP_LIKE(Title, '(^|[^[:alnum:]''])[[:lower:]]', 'c'))
    UNION ALL
    SELECT  7, 'AUTHORS: ids run 1..N without gaps (N shown)',
            (SELECT COUNT(*) FROM AUTHORS),
            (SELECT IF(MIN(Author_id) = 1, MAX(Author_id), -1) FROM AUTHORS)
    UNION ALL
    SELECT  8, 'AUTHORS: one row per distinct name in the source',
            (SELECT COUNT(DISTINCT Name) FROM work_author_list
              WHERE Name NOT IN (SELECT Name FROM work_not_a_name)),
            (SELECT COUNT(*) FROM AUTHORS)
    UNION ALL
    SELECT  9, 'AUTHORS: duplicate names',
            0,
            (SELECT COUNT(*) - COUNT(DISTINCT Name) FROM work_author)
    UNION ALL
    SELECT 10, 'AUTHORS: blank or placeholder names, stray or double spaces',
            0,
            (SELECT COUNT(*) FROM work_author
              WHERE Name IN (SELECT Name FROM work_not_a_name)
                 OR Name LIKE ' %' OR Name LIKE '% ' OR Name LIKE '%  %')
    UNION ALL
    SELECT 11, 'AUTHORS: names with a word that starts in lower case',
            0,
            (SELECT COUNT(*) FROM AUTHORS WHERE REGEXP_LIKE(Name, '(^|[^[:alnum:]''])[[:lower:]]', 'c'))
    UNION ALL
    SELECT 12, 'AUTHORS: authors that are not linked to any book',
            0,
            (SELECT COUNT(*) FROM AUTHORS AS a LEFT JOIN BOOK_AUTHORS AS ba ON ba.Author_id = a.Author_id WHERE ba.Author_id IS NULL)
    UNION ALL
    SELECT 13, 'BOOK_AUTHORS: one row per distinct (book, author) pair in the source',
            (SELECT COUNT(DISTINCT Isbn, Name) FROM work_author_list
              WHERE Name NOT IN (SELECT Name FROM work_not_a_name)),
            (SELECT COUNT(*) FROM BOOK_AUTHORS)
    UNION ALL
    SELECT 14, 'BOOK_AUTHORS: rows pointing at a missing book or author',
            0,
            (SELECT COUNT(*) FROM BOOK_AUTHORS AS ba
               LEFT JOIN BOOK    AS b ON b.Isbn = ba.Isbn
               LEFT JOIN AUTHORS AS a ON a.Author_id = ba.Author_id
              WHERE b.Isbn IS NULL OR a.Author_id IS NULL)
    UNION ALL
    SELECT 15, 'BOOK_AUTHORS: books without an author = books with no name in the source',
            @source_books - (SELECT COUNT(DISTINCT Isbn) FROM work_author_list
                              WHERE Name NOT IN (SELECT Name FROM work_not_a_name)),
            (SELECT COUNT(*) FROM BOOK AS b LEFT JOIN BOOK_AUTHORS AS ba ON ba.Isbn = b.Isbn WHERE ba.Isbn IS NULL)
    UNION ALL
    SELECT 16, 'BORROWER: one row per borrower in the source file',
            @source_borrowers,
            (SELECT COUNT(*) FROM BORROWER)
    UNION ALL
    SELECT 17, 'BORROWER: distinct SSNs = number of borrowers',
            (SELECT COUNT(*) FROM BORROWER),
            (SELECT COUNT(DISTINCT Ssn) FROM BORROWER)
    UNION ALL
    SELECT 18, 'BORROWER: names with stray spaces or a lower-case word',
            0,
            (SELECT COUNT(*) FROM BORROWER
              WHERE Bname LIKE ' %' OR Bname LIKE '% ' OR Bname LIKE '%  %'
                 OR REGEXP_LIKE(Bname, '(^|[^[:alnum:]''])[[:lower:]]', 'c'))
    UNION ALL
    SELECT 19, 'BOOK_LOANS and FINES: empty (no source data yet)',
            0,
            (SELECT COUNT(*) FROM BOOK_LOANS) + (SELECT COUNT(*) FROM FINES)
) AS c
ORDER BY c.check_no;


DROP TABLE work_author;
DROP TABLE work_author_list;
DROP TABLE work_not_a_name;
DROP TABLE work_numbers;

SET SQL_NOTES = @OLD_SQL_NOTES;


-- The four deliverables (LIMIT so Workbench shows all rows, not just 1000)
SELECT Isbn, Title
FROM BOOK
ORDER BY Isbn
LIMIT 1000000;

SELECT Author_id, Name
FROM AUTHORS
ORDER BY Author_id
LIMIT 1000000;

SELECT Author_id, Isbn
FROM BOOK_AUTHORS
ORDER BY Author_id, Isbn
LIMIT 1000000;

SELECT Card_id, Ssn, Bname, Address, Phone
FROM BORROWER
ORDER BY Card_id
LIMIT 1000000;
