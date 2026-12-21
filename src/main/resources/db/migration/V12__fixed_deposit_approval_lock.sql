CREATE TABLE fixed_deposit_approval_lock (
    id INT PRIMARY KEY,
    CONSTRAINT chk_fd_approval_lock_singleton CHECK (id = 1)
);

INSERT INTO fixed_deposit_approval_lock(id) VALUES (1);
