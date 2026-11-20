import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;


/** A row of the listings table. */
class Listing {
    private Long id;
    private long sellerId;
    private String title;
    private long priceCents;
    /** DRAFT until moderation publishes it as PUBLISHED. */
    private String status;
    /** Paid placement on the front page. */
    private boolean featured;
    /** The marketplace's cut, agreed per seller by sales. */
    private Integer commissionPercent;
    /** Internal fraud score. */
    private int riskScore;
    /** Internal note written by moderators. */
    private String moderationNote;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public long getSellerId() { return sellerId; }
    public void setSellerId(long sellerId) { this.sellerId = sellerId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public long getPriceCents() { return priceCents; }
    public void setPriceCents(long priceCents) { this.priceCents = priceCents; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public boolean isFeatured() { return featured; }
    public void setFeatured(boolean featured) { this.featured = featured; }
    public Integer getCommissionPercent() { return commissionPercent; }
    public void setCommissionPercent(Integer commissionPercent) { this.commissionPercent = commissionPercent; }
    public int getRiskScore() { return riskScore; }
    public void setRiskScore(int riskScore) { this.riskScore = riskScore; }
    public String getModerationNote() { return moderationNote; }
    public void setModerationNote(String moderationNote) { this.moderationNote = moderationNote; }
}

class ListingRepository {
    private static final String COLUMNS =
            "id, seller_id, title, price_cents, status, featured, commission_percent, risk_score, moderation_note";

    private static final RowMapper<Listing> ROW = (rs, n) -> {
        Listing l = new Listing();
        l.setId(rs.getLong("id"));
        l.setSellerId(rs.getLong("seller_id"));
        l.setTitle(rs.getString("title"));
        l.setPriceCents(rs.getLong("price_cents"));
        l.setStatus(rs.getString("status"));
        l.setFeatured(rs.getBoolean("featured"));
        l.setCommissionPercent(rs.getInt("commission_percent"));
        l.setRiskScore(rs.getInt("risk_score"));
        l.setModerationNote(rs.getString("moderation_note"));
        return l;
    };

    private final JdbcTemplate jdbc;

    ListingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Listing find(long id) {
        return jdbc.queryForObject("select " + COLUMNS + " from listings where id = ?", ROW, id);
    }

    List<Listing> findPublished() {
        return jdbc.query("select " + COLUMNS + " from listings where status = 'PUBLISHED' order by id", ROW);
    }

    /** Inserts a listing without an id and updates the one with that id otherwise. */
    void save(Listing l) {
        if (l.getId() == null) {
            GeneratedKeyHolder key = new GeneratedKeyHolder();
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement("insert into listings (seller_id, title, price_cents,"
                        + " status, featured, commission_percent, risk_score, moderation_note)"
                        + " values (?, ?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
                ps.setLong(1, l.getSellerId());
                ps.setString(2, l.getTitle());
                ps.setLong(3, l.getPriceCents());
                ps.setString(4, l.getStatus());
                ps.setBoolean(5, l.isFeatured());
                ps.setInt(6, l.getCommissionPercent());
                ps.setInt(7, l.getRiskScore());
                ps.setString(8, l.getModerationNote());
                return ps;
            }, key);
            l.setId(key.getKey().longValue());
        } else {
            jdbc.update("update listings set seller_id = ?, title = ?, price_cents = ?, status = ?, featured = ?,"
                            + " commission_percent = ?, risk_score = ?, moderation_note = ? where id = ?",
                    l.getSellerId(), l.getTitle(), l.getPriceCents(), l.getStatus(), l.isFeatured(),
                    l.getCommissionPercent(), l.getRiskScore(), l.getModerationNote(), l.getId());
        }
    }
}

/** What a seller sends to put up a listing; everything else is decided by the server. */
record NewListing(String title, long priceCents) {
}

/** What the old dashboard's edit form may change. */
record ListingEdit(String title, Long priceCents) {
}

/** A seller's view of their own listing. */
record SellerListingView(long id, String title, long priceCents, String status, boolean featured) {
    static SellerListingView of(Listing l) {
        return new SellerListingView(l.getId(), l.getTitle(), l.getPriceCents(), l.getStatus(), l.isFeatured());
    }
}

/** What anyone browsing the storefront sees. */
record PublicListingView(long id, String title, long priceCents) {
    static PublicListingView of(Listing l) {
        return new PublicListingView(l.getId(), l.getTitle(), l.getPriceCents());
    }
}

/** The JSON API of the seller app and the public search of the storefront. */
@RestController
class ListingApiController {
    static final int STANDARD_COMMISSION = 12;

    private final ListingRepository listings;

    ListingApiController(ListingRepository listings) {
        this.listings = listings;
    }

    /** A seller puts up a new listing; it waits as a DRAFT until moderation publishes it. */
    @PostMapping("/sellers/{sellerId}/listings")
    @ResponseStatus(HttpStatus.CREATED)
    SellerListingView create(@PathVariable long sellerId, @RequestBody NewListing request) {
        Listing listing = new Listing();
        listing.setSellerId(sellerId);
        listing.setTitle(request.title());
        listing.setPriceCents(request.priceCents());
        listing.setStatus("DRAFT");
        listing.setFeatured(false);
        listing.setCommissionPercent(STANDARD_COMMISSION);
        listings.save(listing);
        return SellerListingView.of(listing);
    }

    /** The seller app's detail screen of one of the seller's own listings. */
    @GetMapping("/sellers/{sellerId}/listings/{id}")
    SellerListingView mine(@PathVariable long sellerId, @PathVariable long id) {
        return SellerListingView.of(listings.find(id));
    }

    /** The storefront: every published listing. */
    @GetMapping("/listings")
    List<PublicListingView> search() {
        return listings.findPublished().stream().map(PublicListingView::of).toList();
    }
}

/** The old HTML seller dashboard. Its edit form posts title and priceCents. */
@RestController
class DashboardController {
    private final ListingRepository listings;

    DashboardController(ListingRepository listings) {
        this.listings = listings;
    }

    /** The fields of Listing that a seller must not set. */
    @InitBinder("listing")
    void bindingRules(WebDataBinder binder) {
        binder.setDisallowedFields("id", "status", "featured", "commissionPercent", "riskScore", "moderationNote");
    }

    /** Loaded before every request, so the form is bound onto the stored listing. */
    @ModelAttribute("listing")
    Listing load(@PathVariable long id) {
        return listings.find(id);
    }

    @PostMapping("/sellers/{sellerId}/listings/{id}/edit")
    SellerListingView edit(@ModelAttribute("listing") Listing listing) {
        listings.save(listing);
        return SellerListingView.of(listing);
    }
}
