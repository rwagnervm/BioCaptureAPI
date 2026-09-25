package dev.biocapture.persistence;

import java.io.Serializable;
import java.util.Objects;

public class FingerprintId implements Serializable {
    public Long person;
    public Short positionId;

    public FingerprintId() {
    }

    public FingerprintId(Long person, Short positionId) {
        this.person = person;
        this.positionId = positionId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof FingerprintId that)) {
            return false;
        }
        return Objects.equals(person, that.person) && Objects.equals(positionId, that.positionId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(person, positionId);
    }
}