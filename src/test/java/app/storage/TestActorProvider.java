package app.storage;

import app.domain.model.Actor;
import app.domain.service.CurrentActorProvider;

public class TestActorProvider implements CurrentActorProvider {

    private volatile Actor current;

    public TestActorProvider(Actor initial) {
        this.current = initial;
    }

    public static TestActorProvider admin() {
        return new TestActorProvider(Actor.admin(null));
    }

    public void setActor(Actor actor) {
        this.current = actor;
    }

    @Override
    public Actor currentActor() {
        return current;
    }
}
