package dev.seance.web.api;

/** No Bundled_Sample has the requested id; HTTP 404. The message names the id only if it is a valid Sample_Id. */
public class SampleNotFoundException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public SampleNotFoundException(String message) {
        super(message);
    }
}
