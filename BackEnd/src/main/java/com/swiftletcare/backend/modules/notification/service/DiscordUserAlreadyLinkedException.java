package com.swiftletcare.backend.modules.notification.service;

public class DiscordUserAlreadyLinkedException extends RuntimeException {
    public DiscordUserAlreadyLinkedException() {
        super("This Discord user is already linked to another account");
    }
}
