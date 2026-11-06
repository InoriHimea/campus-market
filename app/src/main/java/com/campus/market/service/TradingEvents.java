package com.campus.market.service;

import com.campus.market.domain.Notification;
import com.campus.market.integration.MessagePusher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Persist notifications with the transaction; publish only after successful commit. */
@Service
public class TradingEvents {
    private final NotificationService notifications;
    private final MessagePusher pusher;
    public TradingEvents(NotificationService notifications,MessagePusher pusher){this.notifications=notifications;this.pusher=pusher;}
    public void changed(Long recipientId,String type,String link){
        notifications.notify(recipientId,Notification.Type.SYSTEM,"交易动态","你有新的交易动态，请打开页面查看。",link);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            @Override public void afterCommit(){pusher.push("user:"+recipientId,type,"{\"changed\":true}");}
        });
    }
}
