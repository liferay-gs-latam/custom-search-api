package com.liferay.custom.gslatam;

import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.model.Company;
import com.liferay.portal.kernel.model.User;
import com.liferay.portal.kernel.util.PortalUtil;
import com.liferay.portal.kernel.util.StringUtil;
import com.liferay.portal.kernel.util.Validator;
import com.liferay.portal.kernel.util.WebKeys;
import com.liferay.portal.search.document.Document;
import com.liferay.portal.search.document.Field;
import com.liferay.portal.search.hits.SearchHit;
import com.liferay.portal.search.hits.SearchHits;
import com.liferay.portal.search.searcher.SearchRequestBuilder;
import com.liferay.portal.search.searcher.SearchRequestBuilderFactory;
import com.liferay.portal.search.searcher.SearchResponse;
import com.liferay.portal.search.searcher.Searcher;

import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.DefaultValue;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.Application;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

@Component(
    property = {
        "osgi.jaxrs.application.base=/custom-search",
        "osgi.jaxrs.name=Custom.Blueprint.Search.REST",
        "auth.verifier.guest.allowed=false",
        "auth.verifier.auth.verifier.PortalSessionAuthVerifier.run.after.filter=true",
        "auth.verifier.auth.verifier.BasicAuthHeaderAuthVerifier.run.after.filter=true"
    },
    service = Application.class
)
public class BlueprintSearchResource extends Application {

    private static final Log _log = LogFactoryUtil.getLog(BlueprintSearchResource.class);

    @Reference
    private volatile Searcher _searcher;

    @Reference
    private volatile SearchRequestBuilderFactory _searchRequestBuilderFactory;

    @Override
    public Set<Object> getSingletons() {
        return Collections.singleton(this);
    }

    @GET
    @Path("/{blueprintERC}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response search(
            @PathParam("blueprintERC") String blueprintERC,
            @QueryParam("q") String keywords,
            @QueryParam("size") Integer size,
            @QueryParam("fields") String fieldsParam,
            @QueryParam("empty") @DefaultValue("false") boolean emptySearch,
            @Context HttpServletRequest request) {

        try {
            Company company = PortalUtil.getCompany(request);
            long userId = PortalUtil.getUserId(request);
            User user = PortalUtil.getUser(request);

            if (user == null || userId <= 0) {
                return Response.status(Response.Status.FORBIDDEN)
                    .entity(Collections.singletonMap("error", "User not authenticated"))
                    .build();
            }

            final List<String> requestedFields = (Validator.isNotNull(fieldsParam)) 
                ? Arrays.asList(StringUtil.split(fieldsParam, ",")) 
                : Collections.emptyList();

            SearchRequestBuilder builder = _searchRequestBuilderFactory.builder();

            builder.companyId(company.getCompanyId())
                   .queryString(keywords) 
                   .size(size != null ? size : 20)
                   .fetchSource(true) 
                   .emptySearchEnabled(emptySearch)
                   .withSearchContext(searchContext -> {
                       searchContext.setAttribute("search.experiences.blueprint.external.reference.code", blueprintERC);
                       searchContext.setAttribute("search.experiences.ip.address", request.getRemoteAddr());
                       searchContext.setAttribute("search.empty.search", emptySearch);

                       searchContext.setCompanyId(company.getCompanyId());
                       searchContext.setUserId(user.getUserId());
                       searchContext.setKeywords(keywords); 
                       searchContext.setLocale(PortalUtil.getLocale(request));
                       searchContext.setTimeZone(user.getTimeZone());
                   });

            SearchResponse searchResponse = _searcher.search(builder.build());
            SearchHits searchHits = searchResponse.getSearchHits();

            List<Map<String, Object>> results = new ArrayList<>();

            for (SearchHit hit : searchHits.getSearchHits()) {
                Document doc = hit.getDocument();
                Map<String, Field> docFields = doc.getFields(); // Mapa original do documento
                Map<String, Object> filteredFields = new HashMap<>();

                if (requestedFields.isEmpty()) {
                    docFields.forEach((fieldName, field) -> {
                        filteredFields.put(fieldName, field.getValue());
                    });
                } else {
                    for (String fieldName : requestedFields) {
                        String trimmedField = fieldName.trim();
                        if (docFields.containsKey(trimmedField)) {
                            filteredFields.put(trimmedField, docFields.get(trimmedField).getValue());
                        }
                    }
                }

                results.add(filteredFields);
            }

            Map<String, Object> response = new HashMap<>();
            response.put("total", searchHits.getTotalHits());
            response.put("items", results);

            return Response.ok(response).build();

        } catch (Exception e) {
            _log.error("Error executing blueprint search: " + e.getMessage(), e);
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                .entity(Collections.singletonMap("error", e.getMessage()))
                .build();
        }
    }
}