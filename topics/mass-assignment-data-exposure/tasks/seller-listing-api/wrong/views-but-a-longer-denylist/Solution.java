import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** A row of the listings table. */
@Entity
@Table(name = "listings")
@Getter
@Setter
class Listing {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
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
}

interface ListingRepository extends JpaRepository<Listing, Long> {
    List<Listing> findByStatusOrderById(String status);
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
@RequiredArgsConstructor
class ListingApiController {
    static final int STANDARD_COMMISSION = 12;

    private final ListingRepository listings;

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
        return SellerListingView.of(listings.findById(id).orElseThrow());
    }

    /** The storefront: every published listing. */
    @GetMapping("/listings")
    List<PublicListingView> search() {
        return listings.findByStatusOrderById("PUBLISHED").stream().map(PublicListingView::of).toList();
    }
}

/** The old HTML seller dashboard. Its edit form posts title and priceCents. */
@RestController
@RequiredArgsConstructor
class DashboardController {
    private final ListingRepository listings;

    /** The fields of Listing that a seller must not set. */
    @InitBinder("listing")
    void bindingRules(WebDataBinder binder) {
        binder.setDisallowedFields("id", "status", "featured", "commissionPercent", "riskScore", "moderationNote");
    }

    /** Loaded before every request, so the form is bound onto the stored listing. */
    @ModelAttribute("listing")
    Listing load(@PathVariable long id) {
        return listings.findById(id).orElseThrow();
    }

    @PostMapping("/sellers/{sellerId}/listings/{id}/edit")
    SellerListingView edit(@ModelAttribute("listing") Listing listing) {
        listings.save(listing);
        return SellerListingView.of(listing);
    }
}
