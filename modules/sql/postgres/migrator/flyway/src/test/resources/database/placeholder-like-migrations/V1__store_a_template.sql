CREATE TABLE templates
(
    text VARCHAR(100) NOT NULL
);

INSERT INTO templates (text) VALUES ('Hello, ${name}');
