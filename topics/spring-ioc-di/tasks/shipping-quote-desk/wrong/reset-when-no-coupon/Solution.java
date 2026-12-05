import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

enum Speed { STANDARD, EXPRESS }

interface ShippingRate {
    long priceCents(int weightKg);
}

/**
 * 5.00 plus 1.00 per kg.
 * Primary because return labels (and anything else that just needs "a rate") mean this one.
 */
@Component
@Primary
class StandardRate implements ShippingRate {
    @Override
    public long priceCents(int weightKg) {
        return 500 + 100L * weightKg;
    }
}

/** 12.00 plus 2.00 per kg. */
@Component
class ExpressRate implements ShippingRate {
    @Override
    public long priceCents(int weightKg) {
        return 1200 + 200L * weightKg;
    }
}

/** The marketing team's coupon codes and their discounts in percent. */
@Component
class CouponBook {
    private static final Map<String, Integer> PERCENT_OFF = Map.of("WELCOME10", 10, "SPRING25", 25);

    public Optional<Integer> percentOff(String code) {
        return Optional.ofNullable(PERCENT_OFF.get(code));
    }
}

/** Prices the label a customer prints to send a parcel back. */
@Service
@RequiredArgsConstructor
class ReturnLabelService {
    private final ShippingRate rate;

    public long labelCents(int weightKg) {
        return rate.priceCents(weightKg);
    }
}

/** Quotes a shipment: the rate for the chosen speed, the weekend surcharge for express, then the coupon. */
@Service
class QuoteService {
    static final long WEEKEND_SURCHARGE_CENTS = 300;

    private final ShippingRate standardRate;
    private final ShippingRate expressRate;
    private final CouponBook coupons;
    private final Clock clock;
    private int percentOff;

    QuoteService(@Qualifier("standardRate") ShippingRate standardRate,
                 @Qualifier("expressRate") ShippingRate expressRate,
                 CouponBook coupons,
                 Clock clock) {
        this.standardRate = standardRate;
        this.expressRate = expressRate;
        this.coupons = coupons;
        this.clock = clock;
    }

    public long quote(QuoteRequest request) {
        if (request.coupon() == null) {
            percentOff = 0;
        } else {
            coupons.percentOff(request.coupon()).ifPresent(p -> percentOff = p);
        }
        ShippingRate rate = request.speed() == Speed.EXPRESS ? expressRate : standardRate;
        long price = rate.priceCents(request.weightKg());
        if (request.speed() == Speed.EXPRESS && isWeekend(LocalDate.now(clock))) {
            price += WEEKEND_SURCHARGE_CENTS;
        }
        return price - price * percentOff / 100;
    }

    private static boolean isWeekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
    }
}

record QuoteRequest(int weightKg, Speed speed, String coupon) {
}

record QuoteView(long priceCents) {
}

@RestController
@RequiredArgsConstructor
class QuoteController {
    private final QuoteService quotes;
    private final ReturnLabelService returnLabels;

    @PostMapping("/quotes")
    QuoteView quote(@RequestBody QuoteRequest request) {
        return new QuoteView(quotes.quote(request));
    }

    @GetMapping("/return-labels/price")
    long returnLabel(@RequestParam int weightKg) {
        return returnLabels.labelCents(weightKg);
    }
}
