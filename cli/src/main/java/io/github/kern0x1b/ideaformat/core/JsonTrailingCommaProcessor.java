package io.github.kern0x1b.ideaformat.core;

import com.intellij.application.options.CodeStyle;
import com.intellij.json.JsonElementTypes;
import com.intellij.json.JsonLanguage;
import com.intellij.json.formatter.JsonCodeStyleSettings;
import com.intellij.json.psi.JsonArray;
import com.intellij.json.psi.JsonObject;
import com.intellij.json.psi.impl.JsonRecursiveElementVisitor;
import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.impl.source.codeStyle.PreFormatProcessor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Removes the trailing commas of JSON objects and arrays in the range unless {@code ij_json_keep_trailing_comma} is
 * set: the rule of the platform's {@code JsonTrailingCommaRemover}, which removes them from the whole file whatever
 * range is reformatted. A range here formats its lines only, so the commas outside it stay.
 */
public final class JsonTrailingCommaProcessor implements PreFormatProcessor {

    @Override
    public @NotNull TextRange process(@NotNull ASTNode element, @NotNull TextRange range) {
        var file = element.getPsi().getContainingFile();
        if (!file.getLanguage().is(JsonLanguage.INSTANCE)
                || CodeStyle.getCustomSettings(file, JsonCodeStyleSettings.class).KEEP_TRAILING_COMMA) {
            return range;
        }
        var commas = new ArrayList<PsiElement>();
        file.accept(new JsonRecursiveElementVisitor() {
            @Override
            public void visitArray(@NotNull JsonArray array) {
                super.visitArray(array);
                if (array.getLastChild().getNode().getElementType() == JsonElementTypes.R_BRACKET) {
                    var values = array.getValueList();
                    collectCommas(values.isEmpty() ? array.getFirstChild() : values.getLast(), commas);
                }
            }

            @Override
            public void visitObject(@NotNull JsonObject object) {
                super.visitObject(object);
                if (object.getLastChild().getNode().getElementType() == JsonElementTypes.R_CURLY) {
                    var properties = object.getPropertyList();
                    collectCommas(properties.isEmpty() ? object.getFirstChild() : properties.getLast(), commas);
                }
            }
        });
        var removed = 0;
        for (var comma : commas) {
            if (range.contains(comma.getTextRange())) {
                removed += comma.getTextLength();
                comma.getNode().getTreeParent().removeChild(comma.getNode());
            }
        }
        return range.grown(-removed);
    }

    private static void collectCommas(@Nullable PsiElement lastValueOrOpeningBracket, List<PsiElement> commas) {
        if (lastValueOrOpeningBracket == null) {
            return;
        }
        for (var element = lastValueOrOpeningBracket.getNextSibling(); element != null; element = element.getNextSibling()) {
            var isComma = element.getNode().getElementType() == JsonElementTypes.COMMA
                    || element instanceof PsiErrorElement && ",".equals(element.getText());
            if (isComma) {
                commas.add(element);
            } else if (!(element instanceof PsiComment) && !(element instanceof PsiWhiteSpace)) {
                break;
            }
        }
    }
}
