package kr.terre.renewal.security;

import org.springframework.stereotype.Component;

@Component("renewalCurrentActor")
public class CurrentActor {
    private final CurrentUser current;
    public CurrentActor(CurrentUser current) { this.current = current; }
    public Actor actor() { return current.actor(); }
}
