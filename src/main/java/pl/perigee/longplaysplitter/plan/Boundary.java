package pl.perigee.longplaysplitter.plan;

/**
 * A cut point: one boundary id and the time it sits at (FR-0008, ADR-0022, ADR-0024).
 *
 * <p>The id is stable: moving a boundary keeps it, deleting it removes it for good.
 * A track is identified by the id of the boundary that starts it.
 */
public class Boundary {

    public String id;
    public double timeSec;

    public Boundary() {}

    public Boundary(String id, double timeSec) {
        this.id = id;
        this.timeSec = timeSec;
    }
}
