/*
 * blackduck-alert
 *
 * Copyright (c) 2024 Black Duck Software, Inc.
 *
 * Use subject to the terms and conditions of the Black Duck Software End User Software License and Maintenance Agreement. All rights reserved worldwide.
 */
package com.blackduck.integration.alert.channel.jira.cloud.action;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.blackduck.integration.alert.api.channel.jira.JiraConstants;
import com.blackduck.integration.alert.api.channel.jira.action.JiraGlobalFieldModelTestAction;
import com.blackduck.integration.alert.channel.jira.cloud.JiraCloudProperties;
import com.blackduck.integration.alert.channel.jira.cloud.JiraCloudPropertiesFactory;
import com.blackduck.integration.alert.channel.jira.cloud.descriptor.JiraCloudDescriptor;
import com.blackduck.integration.alert.common.persistence.accessor.FieldUtility;
import com.blackduck.integration.exception.IntegrationException;
import com.blackduck.integration.jira.common.cloud.model.IssueSearchResponseModel;
import com.blackduck.integration.jira.common.cloud.service.IssueSearchService;
import com.blackduck.integration.jira.common.cloud.service.JiraCloudServiceFactory;
import com.blackduck.integration.jira.common.cloud.service.MyPermissionsService;
import com.blackduck.integration.jira.common.model.response.MultiPermissionResponseModel;
import com.blackduck.integration.jira.common.model.response.PermissionModel;
import com.blackduck.integration.rest.exception.IntegrationRestException;
import com.google.gson.Gson;

@Component
public class JiraCloudGlobalFieldModelTestAction extends JiraGlobalFieldModelTestAction {
    public static final Logger logger = LoggerFactory.getLogger(JiraCloudGlobalFieldModelTestAction.class);
    private final JiraCloudPropertiesFactory jiraCloudPropertiesFactory;
    private final Gson gson;

    @Autowired
    public JiraCloudGlobalFieldModelTestAction(JiraCloudPropertiesFactory jiraCloudPropertiesFactory, Gson gson) {
        this.jiraCloudPropertiesFactory = jiraCloudPropertiesFactory;
        this.gson = gson;
    }

    @Override
    protected boolean isAppCheckEnabled(FieldUtility fieldUtility) {
        // Keeping this two lines to improve readability (storing one bit until GC won't kill us)
        boolean isPluginCheckDisabled = fieldUtility.getBooleanOrFalse(JiraCloudDescriptor.KEY_JIRA_DISABLE_PLUGIN_CHECK);
        return !isPluginCheckDisabled;
    }

    @Override
    protected boolean isAppMissing(FieldUtility fieldUtility) throws IntegrationException {
        JiraCloudProperties jiraProperties = jiraCloudPropertiesFactory.createJiraProperties(fieldUtility);
        JiraCloudServiceFactory jiraCloudServiceFactory = jiraProperties.createJiraServicesCloudFactory(logger, gson);
        // Forge apps are not registered in UPM (/rest/plugins/1.0/), so isAppInstalled() always returns false for them.
        // Instead, verify the jira:entityProperty module is active by running a JQL query that uses the indexed property.
        // Jira returns 400 "unknown field" if the entity property module is not registered.
        IssueSearchService issueSearchService = jiraCloudServiceFactory.createIssueSearchService();
        try {
            String propertyJql = String.format("issue.property[%s].provider IS NOT EMPTY OR issue.property[%s].provider IS EMPTY",
                JiraConstants.JIRA_ISSUE_PROPERTY_KEY, JiraConstants.JIRA_ISSUE_PROPERTY_KEY);
            issueSearchService.queryForIssuePage(propertyJql, null, 1);
            return false;
        } catch (IntegrationRestException e) {
            if (400 == e.getHttpStatusCode()) {
                logger.debug("Jira returned 400 for entity property JQL — '{}' Forge app entity property module not registered.", JiraConstants.JIRA_ALERT_APP_NAME);
                return true;
            }
            throw e;
        }
    }

    @Override
    protected boolean canUserGetIssues(FieldUtility fieldUtility) throws IntegrationException {
        JiraCloudProperties jiraProperties = jiraCloudPropertiesFactory.createJiraProperties(fieldUtility);
        JiraCloudServiceFactory jiraCloudServiceFactory = jiraProperties.createJiraServicesCloudFactory(logger, gson);
        IssueSearchService issueSearchService = jiraCloudServiceFactory.createIssueSearchService();
        // for jira cloud api v3 the jql query cannot be unbounded so use a JQL query with an or clause to guarantee
        // returning results.
        IssueSearchResponseModel issueSearchResponseModel = issueSearchService.queryForIssuePage("reporter IS NOT EMPTY OR reporter IS EMPTY order by created DESC", null, 1);
        return null != issueSearchResponseModel.getIssues();
    }

    @Override
    protected boolean isUserAdmin(FieldUtility fieldUtility) throws IntegrationException {
        JiraCloudProperties jiraProperties = jiraCloudPropertiesFactory.createJiraProperties(fieldUtility);
        JiraCloudServiceFactory jiraCloudServiceFactory = jiraProperties.createJiraServicesCloudFactory(logger, gson);
        MyPermissionsService myPermissionsService = jiraCloudServiceFactory.createMyPermissionsService();
        MultiPermissionResponseModel myPermissions = myPermissionsService.getMyPermissions(JiraGlobalFieldModelTestAction.JIRA_ADMIN_PERMISSION_NAME);
        PermissionModel adminPermission = myPermissions.extractPermission(JiraGlobalFieldModelTestAction.JIRA_ADMIN_PERMISSION_NAME);
        return null != adminPermission && adminPermission.getHavePermission();
    }

    @Override
    protected String getChannelDisplayName() {
        return JiraCloudDescriptor.JIRA_LABEL;
    }

}
