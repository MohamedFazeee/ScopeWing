-- Allow accounts to be created before an investor profile is provided.
ALTER TABLE users
    MODIFY COLUMN age INT NULL,
    MODIFY COLUMN risk_tolerance VARCHAR(20) NULL;
