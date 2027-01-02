package lk.swiftlogistics.order.limits;

/** What is limited. The numbers are in application.yaml. */
public enum Limit {
    /** Logins and new accounts from one address. */
    VISITOR,
    /** Logins with one email from one address. */
    LOGIN,
    /** New orders of one client. */
    ORDER
}
