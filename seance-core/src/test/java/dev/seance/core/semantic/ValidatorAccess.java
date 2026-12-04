package dev.seance.core.semantic;

import dev.seance.core.ast.Program;

/** Test-only access to the Validator without its exception boundary. */
public final class ValidatorAccess {

    private ValidatorAccess() {
    }

    public static Program validateUnguarded(Program program) {
        return new Validator().validateUnguarded(program);
    }
}
