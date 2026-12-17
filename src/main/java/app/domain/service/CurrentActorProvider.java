package app.domain.service;

import app.domain.model.Actor;

@FunctionalInterface
public interface CurrentActorProvider {
    Actor currentActor();
}
