package nl.stijlaartit.spring.oas.generator.serialization;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Resolves name clashes in generated code with numeric suffixes.
 */
final class UniqueNames {

    private UniqueNames() {
    }

    /**
     * The preferred name, or the preferred name with the lowest suffix, starting at 2, that is not taken.
     */
    static String allocate(String preferred, Predicate<String> taken) {
        String name = preferred;
        for (int suffix = 2; taken.test(name); suffix++) {
            name = preferred + suffix;
        }
        return name;
    }

    /**
     * Makes the names unique and different from the reserved names, keeping their order. The first occurrence of a
     * name keeps it, and a suffixed name never takes a name that occurs in the list itself.
     */
    static List<String> deduplicate(List<String> names, Set<String> reserved) {
        Set<String> preferred = new HashSet<>(names);
        Set<String> used = new HashSet<>(reserved);
        List<String> result = new ArrayList<>();
        for (String name : names) {
            String unique = used.contains(name)
                    ? allocate(name, candidate -> used.contains(candidate) || preferred.contains(candidate))
                    : name;
            used.add(unique);
            result.add(unique);
        }
        return result;
    }
}
