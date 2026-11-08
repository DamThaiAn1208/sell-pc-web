package iuh.fit.webpc.config;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
import org.springframework.stereotype.Component;

@Component("money")
public class MoneyFormatter {
    public String format(BigDecimal value) {
        return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN"))
                .format(value == null ? BigDecimal.ZERO : value) + " ₫";
    }
}
