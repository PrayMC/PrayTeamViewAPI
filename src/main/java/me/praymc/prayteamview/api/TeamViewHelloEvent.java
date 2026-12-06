package me.praymc.prayteamview.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** 모드가 팀뷰 핸드셰이크를 마쳤을 때 — 여기서 첫 {@link PrayTeamViewAPI#sendSnapshot} 을 보낸다. */
public final class TeamViewHelloEvent extends PlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    public TeamViewHelloEvent(Player player) {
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
