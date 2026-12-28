package org.telegram.ui;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.NotificationCenter;

import java.util.ArrayList;

@SuppressLint("ViewConstructor")
public class MessageEnterTransitionContainer extends View {

    private ArrayList<Transition> transitions = new ArrayList<>();
    private Transition editorOwner;
    private final int currentAccount;
    private final ViewGroup parent;

    private final Runnable hideRunnable = () -> {
        if (transitions.isEmpty()) setVisibility(View.GONE);
    };

    public MessageEnterTransitionContainer(ViewGroup parent, int currentAccount) {
        super(parent.getContext());
        this.parent = parent;
        this.currentAccount = currentAccount;
    }

    public interface Transition {
        void onDraw(Canvas canvas);
    }

    // Outgoing bubbles can overlap. Only the newest text send drives the shared input field.
    void addTextTransition(Transition transition) {
        editorOwner = transition;
        addTransition(transition);
    }

    boolean ownsEditor(Transition transition) {
        return editorOwner == transition;
    }

    void addTransition(Transition transition) {
        transitions.add(transition);
        checkVisibility();
        parent.invalidate();
    }

    void removeTransition(Transition transition) {
        if (editorOwner == transition) editorOwner = null;
        transitions.remove(transition);
        checkVisibility();
        parent.invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (transitions.isEmpty()) {
            return;
        }
        for (int i = 0; i < transitions.size(); i++) {
            transitions.get(i).onDraw(canvas);
        }
    }

    private void checkVisibility() {
        NotificationCenter notifications = NotificationCenter.getInstance(currentAccount);
        notifications.removeDelayed(hideRunnable);
        if (transitions.isEmpty()) {
            if (getVisibility() != View.GONE) notifications.doOnIdle(hideRunnable);
        } else if (getVisibility() != View.VISIBLE) {
            setVisibility(View.VISIBLE);
        }
    }

    public boolean isRunning() {
        return transitions.size() > 0;
    }
}
