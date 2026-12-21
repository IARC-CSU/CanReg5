package fr.iarc.canreg.restapi.model;

/**
 * Import behaviour for bulk CSV/TSV uploads.
 */
public enum BulkImportBehaviour {
    /** Create new records only; skip existing records. */
    CREATE_ONLY,
    /** Reject/skip records that already exist without modifying them. */
    REJECT,
    /** Create new records; for existing records, update only non-empty input variables. */
    UPDATE,
    /** Create new records; for existing records, overwrite all non-internal variables (including empty values). */
    OVERWRITE
}
