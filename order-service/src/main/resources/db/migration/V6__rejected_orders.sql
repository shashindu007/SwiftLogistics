-- Why a system refused the order. Empty as long as the order is not REJECTED.
ALTER TABLE client_order ADD COLUMN rejection_reason varchar(500);
