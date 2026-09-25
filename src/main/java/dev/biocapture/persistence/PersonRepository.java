package dev.biocapture.persistence;

import java.util.Optional;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class PersonRepository implements PanacheRepositoryBase<Person, Long> {
    public Optional<Person> findByIdentifier(String identifier) {
        return find("identifier", identifier).firstResultOptional();
    }
}