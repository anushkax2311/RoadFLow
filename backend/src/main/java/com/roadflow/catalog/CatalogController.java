package com.roadflow.catalog;

import com.roadflow.chainage.Alignment;
import com.roadflow.db.Db;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lists used to fill in forms. */
@RestController
public class CatalogController {

    /** {@code realignment} explains how to write chainage, or is null. */
    record PackageView(String code, String name, String start, String end, String realignment) {}

    record LayerView(String code, String name, int seq) {}

    private final Db db;

    public CatalogController(Db db) {
        this.db = db;
    }

    @GetMapping("/api/packages")
    List<PackageView> packages() {
        return db.query("SELECT code, name, length_m, realign_at_m, realign_to_m "
                        + "FROM road_package ORDER BY code",
                row -> {
                    Alignment road = Alignment.read(row);
                    return new PackageView(row.getString("code"), row.getString("name"),
                            road.start(0), road.end(row.getInt("length_m")),
                            road.hasJump() ? "On this package " + road.describe()
                                    + ". Add BK (before) or AH (after) to a chainage in between"
                                    : null);
                });
    }

    @GetMapping("/api/layers")
    List<LayerView> layers() {
        return db.query("SELECT code, name, seq FROM layer ORDER BY seq",
                row -> new LayerView(row.getString("code"), row.getString("name"),
                        row.getInt("seq")));
    }
}
