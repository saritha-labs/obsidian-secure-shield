-- PostgreSQL Row Level Security sample for a production deployment.
-- The demo enforces the same ownership rule at query level so it also runs on H2.

ALTER TABLE members ENABLE ROW LEVEL SECURITY;
ALTER TABLE loans ENABLE ROW LEVEL SECURITY;

-- Members see only their own row. Staff roles bypass through a policy that checks
-- a session setting written by the application at the start of each transaction.
CREATE POLICY member_self_or_staff ON members
  USING (
    username = current_setting('app.current_member', true)
    OR current_setting('app.current_role', true) IN ('LIBRARIAN', 'ADMIN')
  );

CREATE POLICY loan_owner_or_staff ON loans
  USING (
    member_id = (SELECT id FROM members
                 WHERE username = current_setting('app.current_member', true))
    OR current_setting('app.current_role', true) IN ('LIBRARIAN', 'ADMIN')
  );

-- The application role must not own the tables or have BYPASSRLS.
-- Set the settings per transaction, for example from a Hibernate StatementInspector:
--   SET LOCAL app.current_member = 'alice';
--   SET LOCAL app.current_role   = 'MEMBER';
