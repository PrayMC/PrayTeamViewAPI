package me.praymc.prayteamview.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** 모드가 랠리 상태를 요청했을 때(접속·월드 전환마다) — 여기서 {@link PrayTeamViewAPI#sendRally} 를 보낸다. */
public final class RallyHelloEvent extends PlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public RallyHelloEvent(Player player) {
        super(player);
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
