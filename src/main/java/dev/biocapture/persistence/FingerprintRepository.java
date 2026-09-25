package dev.biocapture.persistence;

import java.util.List;
import java.util.Optional;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class FingerprintRepository implements PanacheRepositoryBase<Fingerprint, FingerprintId> {
    public List<FingerprintCacheRow> listCacheRows() {
        return getEntityManager().createQuery("""
                select new dev.biocapture.persistence.FingerprintCacheRow(
                    f.person.id,
                    f.person.identifier,
                    f.person.name,
                    f.positionId,
                    f.templateBytes)
                from Fingerprint f
                """, FingerprintCacheRow.class).getResultList();
    }

    public Optional<Fingerprint> findByPersonAndPosition(Person person, short position) {
        return find("person = ?1 and positionId = ?2", person, position).firstResultOptional();
    }
}