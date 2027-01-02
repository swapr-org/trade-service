package app.swapr.trade.config;

import app.swapr.trade.dto.CancelOffersRequest;
import app.swapr.trade.dto.ListingSummary;
import app.swapr.trade.dto.OfferPage;
import app.swapr.trade.dto.OfferRequest;
import app.swapr.trade.dto.OfferResponse;
import app.swapr.trade.dto.SystemMessageRequest;
import app.swapr.trade.dto.TradeRefusal;
import app.swapr.trade.dto.TradeRequest;
import app.swapr.trade.exception.FieldError;
import app.swapr.trade.model.OfferItemSide;
import app.swapr.trade.model.OfferStatus;
import java.util.UUID;
import org.springframework.aot.hint.BindingReflectionHintsRegistrar;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;

@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(NativeImageHints.class)
class NativeImageHints implements RuntimeHintsRegistrar {

  @Override
  public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
    hints.reflection().registerType(UUID[].class);
    new BindingReflectionHintsRegistrar().registerReflectionHints(hints.reflection(),
        FieldError.class, OfferRequest.class, OfferResponse.class, OfferPage.class, ListingSummary.class,
        TradeRequest.class, TradeRefusal.class, CancelOffersRequest.class, OfferStatus.class, OfferItemSide.class,
        SystemMessageRequest.class);
  }
}
